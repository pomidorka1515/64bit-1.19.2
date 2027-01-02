package net.minecraft.client.renderer;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Queues;
import com.google.common.collect.Sets;
import com.google.gson.JsonSyntaxException;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Matrix3f;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import com.mojang.math.Vector4f;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map.Entry;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.SortedSet;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.ChunkBufferArena;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.GpuBlockEntityBatch;
import net.minecraft.client.renderer.chunk.GpuModelBatch;
import net.minecraft.client.renderer.chunk.GpuTerrainPipeline;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.culling.DepthOcclusionCuller;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.culling.OcclusionMesh;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SculkChargeParticleOptions;
import net.minecraft.core.particles.ShriekParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.ParticleUtils;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;

@OnlyIn(Dist.CLIENT)
public class LevelRenderer implements ResourceManagerReloadListener, AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int CHUNK_SIZE = 16;
    private static final int HALF_CHUNK_SIZE = 8;
    private static final float SKY_DISC_RADIUS = 512.0F;
    private static final int MINIMUM_ADVANCED_CULLING_DISTANCE = 60;
    private static final double CEILED_SECTION_DIAGONAL = Math.ceil(Math.sqrt(3.0D) * 16.0D);
    private static final int MIN_FOG_DISTANCE = 32;
    private static final int RAIN_RADIUS = 10;
    private static final int RAIN_DIAMETER = 2 * RAIN_RADIUS + 1;
    private static final int FAST_RAIN_RADIUS = 5;
    private static final int TRANSPARENT_SORT_COUNT = 15;
    private static final boolean DISABLE_TERRAIN_HIZ = Boolean.getBoolean("minecraft.disableTerrainHiZ");
    private static final boolean DISABLE_GPU_MODELS = Boolean.getBoolean("minecraft.disableGpuModels");
    private static final int HALF_A_SECOND_IN_MILLIS = 500;
    private static final ResourceLocation MOON_LOCATION = new ResourceLocation("textures/environment/moon_phases.png");
    private static final ResourceLocation SUN_LOCATION = new ResourceLocation("textures/environment/sun.png");
    private static final ResourceLocation CLOUDS_LOCATION = new ResourceLocation("textures/environment/clouds.png");
    private static final ResourceLocation END_SKY_LOCATION = new ResourceLocation("textures/environment/end_sky.png");
    private static final ResourceLocation FORCEFIELD_LOCATION = new ResourceLocation("textures/misc/forcefield.png");
    private static final ResourceLocation RAIN_LOCATION = new ResourceLocation("textures/environment/rain.png");
    private static final ResourceLocation SNOW_LOCATION = new ResourceLocation("textures/environment/snow.png");
    public static final Direction[] DIRECTIONS = Direction.values();
    private final Minecraft minecraft;
    private final EntityRenderDispatcher entityRenderDispatcher;
    @Nullable private CameraRelativePosition exactRenderCamera;
    @Nullable private SectorVec3 exactRenderCameraPosition;
    private final BlockEntityRenderDispatcher blockEntityRenderDispatcher;
    private final RenderBuffers renderBuffers;
    @Nullable private ChunkBufferArena chunkBufferArena;
    @Nullable private volatile GpuTerrainPipeline gpuTerrain;
    @Nullable private GpuModelBatch gpuModels;
    @Nullable private GpuBlockEntityBatch gpuBlockEntities;
    private boolean warnedGpuModelsUnavailable;
    private boolean warnedGpuBlockEntitiesUnavailable;
    private boolean builtInModelShaders;
    private boolean builtInBlockEntityShaders;
    private boolean warnedGpuTerrainUnavailable;
    private boolean gpuTerrainFrame;
    private boolean builtInTerrainShaders;
    private final Set<ChunkRenderDispatcher.RenderChunk> terrainSectionUpdates = ConcurrentHashMap.newKeySet();
    private final Set<ChunkRenderDispatcher.RenderChunk> dirtyTerrainUpdates = ConcurrentHashMap.newKeySet();
    private final Map<BlockPos, DirtyTerrainTile> dirtyTerrainTiles = Maps.newLinkedHashMap();
    private final Map<ChunkRenderDispatcher.RenderChunk, DirtyTerrainTile> dirtyTerrainMembership = Maps.newHashMap();
    private final Map<ChunkRenderDispatcher.RenderChunk, List<BlockEntity>> retainedBlockEntities = Maps.newHashMap();
    private final Map<ChunkRenderDispatcher.RenderChunk, List<BlockEntity>> legacyBlockEntities = Maps.newLinkedHashMap();
    private final Map<ChunkRenderDispatcher.RenderChunk, List<SignBlockEntity>> retainedSignText = Maps.newLinkedHashMap();
    private final Set<ChunkRenderDispatcher.RenderChunk> translucentSections = new LinkedHashSet<>();
    private final ChunkRenderDispatcher.RenderChunk[] translucentSortCandidates = new ChunkRenderDispatcher.RenderChunk[TRANSPARENT_SORT_COUNT];
    private final double[] translucentSortDistances = new double[TRANSPARENT_SORT_COUNT];
    private boolean warnedChunkArenaUnavailable;
    @Nullable private ClientLevel level;
    private final BlockingQueue<ChunkRenderDispatcher.RenderChunk> recentlyCompiledChunks = new LinkedBlockingQueue<>();
    private final AtomicReference<LevelRenderer.RenderChunkStorage> renderChunkStorage = new AtomicReference<>();
    private final ObjectArrayList<LevelRenderer.RenderChunkInfo> renderChunksInFrustum = new ObjectArrayList<>(10000);
    private final DepthOcclusionCuller depthCuller = new DepthOcclusionCuller();
    private final ObjectArrayList<LevelRenderer.RenderChunkInfo> visibleRenderChunks = new ObjectArrayList<>(10000);
    private CameraRelativePosition chunkLayerCamera;
    private final Matrix4f lastDepthView = new Matrix4f();
    private final Matrix4f lastDepthProjection = new Matrix4f();
    private final ChunkRenderDispatcher.RenderChunk[] depthCandidates = new ChunkRenderDispatcher.RenderChunk[512];
    private final OcclusionMesh[] depthMeshes = new OcclusionMesh[512];
    private final int[] depthCandidateIndices = new int[512];
    private int depthCandidateCount;
    private boolean depthCullingValid;
    @Nullable private Frustum lastDepthFrustum;
    private long lastDepthFrustumVersion;
    @Nullable private RenderChunkStorage lastFrustumStorage;
    @Nullable private Frustum lastAppliedFrustum;
    private long lastAppliedFrustumVersion = -1;
    private final Set<BlockEntity> globalBlockEntities = Sets.newHashSet();
    @Nullable private Future<?> lastFullRenderChunkUpdate;
    @Nullable private ViewArea viewArea;
    @Nullable private VertexBuffer starBuffer;
    @Nullable private VertexBuffer skyBuffer;
    @Nullable private VertexBuffer darkBuffer;
    private boolean generateClouds = true;
    @Nullable private VertexBuffer cloudBuffer;
    private final RunningTrimmedMean frameTimes = new RunningTrimmedMean(100);
    private int ticks;
    private final Int2ObjectMap<BlockDestructionProgress> destroyingBlocks = new Int2ObjectOpenHashMap<>();
    private final Object2ObjectMap<BlockPos, SortedSet<BlockDestructionProgress>> destructionProgress = new Object2ObjectOpenHashMap<>();
    private final Map<BlockPos, SoundInstance> playingRecords = Maps.newHashMap();
    @Nullable private RenderTarget entityTarget;
    @Nullable private PostChain entityEffect;
    @Nullable private RenderTarget translucentTarget;
    @Nullable private RenderTarget itemEntityTarget;
    @Nullable private RenderTarget particlesTarget;
    @Nullable private RenderTarget weatherTarget;
    @Nullable private RenderTarget cloudsTarget;
    @Nullable private PostChain transparencyChain;
    private Int1088 lastCameraBlockX;
    private int lastCameraChunkY = Integer.MIN_VALUE;
    private Int1088 lastCameraBlockZ;
    private Int1088 prevCamX;
    private int prevCamY = Integer.MIN_VALUE;
    private Int1088 prevCamZ;
    private int prevCloudX = Integer.MIN_VALUE;
    private int prevCloudY = Integer.MIN_VALUE;
    private int prevCloudZ = Integer.MIN_VALUE;
    private Vec3 prevCloudColor = Vec3.ZERO;
    @Nullable private CloudStatus prevCloudsType;
    @Nullable private ChunkRenderDispatcher chunkRenderDispatcher;
    private final RenderRegionCache renderRegionCache = new RenderRegionCache();
    private final ObjectArrayList<ChunkRenderDispatcher.RenderChunk> deferredChunkBuilds = new ObjectArrayList<>();
    private int lastViewDistance = -1;
    private int renderedEntities;
    private int culledEntities;
    private Frustum cullingFrustum;
    private boolean captureFrustum;
    @Nullable private Frustum capturedFrustum;
    private final Vector4f[] frustumPoints = new Vector4f[8];
    private SectorVec3 exactFrustumPosition;
    private SectorVec3 transparentCameraOld;
    private boolean needsFullRenderChunkUpdate = true;
    private boolean lastConnectivityCull;
    private final AtomicLong nextFullUpdateMillis = new AtomicLong(0L);
    private int rainSoundTime;
    private final float[] rainSizeX = new float[1024];
    private final float[] rainSizeZ = new float[1024];
    private final RandomSource weatherRandom = RandomSource.create(0L);
    private final BlockPos.MutableBlockPos weatherSample = new BlockPos.MutableBlockPos();
    private final WeatherColumnCache weatherCache = new WeatherColumnCache();
    @Nullable private GpuWeatherRenderer gpuWeather;
    private final BlockPos.MutableBlockPos dirtyTerrainTileLookup = new BlockPos.MutableBlockPos();
    private final Int1088[] weatherColumnsX = new Int1088[RAIN_DIAMETER];
    private final Int1088[] weatherColumnsZ = new Int1088[RAIN_DIAMETER];
    private Int1088 weatherBaseX;
    private Int1088 weatherBaseZ;

    public LevelRenderer(Minecraft pMinecraft, EntityRenderDispatcher pEntityRenderDispatcher, BlockEntityRenderDispatcher pBlockEntityRenderDispatcher, RenderBuffers pRenderBuffers) {
        this.minecraft = pMinecraft;
        this.entityRenderDispatcher = pEntityRenderDispatcher;
        this.blockEntityRenderDispatcher = pBlockEntityRenderDispatcher;
        this.renderBuffers = pRenderBuffers;
        for (int i = 0; i < 32; ++i) {
            for (int j = 0; j < 32; ++j) {
                float f = (float) (j - 16);
                float f1 = (float) (i - 16);
                float f2 = Mth.sqrt(f * f + f1 * f1);
                this.rainSizeX[i << 5 | j] = -f1 / f2;
                this.rainSizeZ[i << 5 | j] = f / f2;
            }
        }

        this.createStars();
        this.createLightSky();
        this.createDarkSky();
    }

    private void renderSnowAndRain(LightTexture pLightTexture, float pPartialTick, double pCamX, double pCamY, double pCamZ) {
        ClientLevel level = this.minecraft.level;
        float rainLevel = level.getRainLevel(pPartialTick);
        if (rainLevel <= 0.0F) return;

        int radius = Minecraft.useFancyGraphics() ? RAIN_RADIUS : FAST_RAIN_RADIUS;
        SectorVec3 exactCamera = this.minecraft.gameRenderer.getMainCamera().exactPosition();
        CameraRelativePosition camera = this.exactRenderCamera != null ? this.exactRenderCamera
                : CameraRelativePosition.of(exactCamera != null ? exactCamera : SectorVec3.fromApproximate(pCamX, pCamY, pCamZ));
        ShaderInstance shader = this.minecraft.gameRenderer.getShader("weather");
        // Preserve the legacy clamped geometry at the literal edges of the wide world.
        if (shader == null || !hasWeatherRoom(camera.baseX(), radius) || !hasWeatherRoom(camera.baseZ(), radius)
                || camera.baseY() < Integer.MIN_VALUE + radius || camera.baseY() > Integer.MAX_VALUE - radius) {
            this.renderSnowAndRainLegacy(pLightTexture, pPartialTick, level, rainLevel, camera, radius);
            return;
        }

        if (this.gpuWeather == null) this.gpuWeather = new GpuWeatherRenderer(this.weatherCache);
        int rainTexture = this.minecraft.getTextureManager().getTexture(RAIN_LOCATION).getId();
        int snowTexture = this.minecraft.getTextureManager().getTexture(SNOW_LOCATION).getId();
        pLightTexture.turnOnLightLayer();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(Minecraft.useShaderTransparency());
        try {
            this.gpuWeather.draw(level, camera, radius, this.ticks, pPartialTick, rainLevel,
                    shader, rainTexture, snowTexture, RenderSystem.getShaderTexture(2));
        } finally {
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            pLightTexture.turnOffLightLayer();
        }
    }

    private static boolean hasWeatherRoom(Int1088 base, int radius) {
        return WorldBounds.clampMinBlockOffset(base, -radius) == -radius && WorldBounds.clampMaxBlockOffset(base, radius) == radius;
    }

    private void renderSnowAndRainLegacy(LightTexture pLightTexture, float pPartialTick, ClientLevel level, float f,
                                         CameraRelativePosition weatherCamera, int l) {
        if (f > 0.0F) {
            pLightTexture.turnOnLightLayer();
            Int1088 i = weatherCamera.baseX();
            int j = weatherCamera.baseY();
            Int1088 k = weatherCamera.baseZ();
            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder bufferbuilder = tesselator.getBuilder();
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();

            RenderSystem.depthMask(Minecraft.useShaderTransparency());
            int i1 = -1;
            float f1 = (float) this.ticks + pPartialTick;
            RenderSystem.setShader(GameRenderer::getParticleShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            BlockPos.MutableBlockPos blockpos$mutableblockpos = this.weatherSample;
            RandomSource randomsource = this.weatherRandom;
            this.weatherBaseX = prepareWeatherAxis(i, this.weatherBaseX, this.weatherColumnsX);
            this.weatherBaseZ = prepareWeatherAxis(k, this.weatherBaseZ, this.weatherColumnsZ);

            for (int zOffset = -l; zOffset <= l; ++zOffset) {
                Int1088 j1 = this.weatherColumnsZ[zOffset + RAIN_RADIUS];
                double relativeZ = weatherCamera.relativeZ(j1) + 0.5D;
                int seedZ = j1.fitsLong() ? (int) j1.lowLimb() : (int) j1.hash();
                for (int xOffset = -l; xOffset <= l; ++xOffset) {
                    Int1088 k1 = this.weatherColumnsX[xOffset + RAIN_RADIUS];
                    // Subtract integral coordinates before converting to floating point.
                    double relativeX = weatherCamera.relativeX(k1) + 0.5D;
                    int l1 = (zOffset + 16) * 32 + xOffset + 16;
                    double d0 = (double) this.rainSizeX[l1] * 0.5D;
                    double d1 = (double) this.rainSizeZ[l1] * 0.5D;
                    blockpos$mutableblockpos.set(k1, j, j1);
                    Biome biome = level.getBiome(blockpos$mutableblockpos).value();
                    if (biome.getPrecipitation() != Biome.Precipitation.NONE) {
                        LevelChunk column = level.getChunkSource().getChunkAt(blockpos$mutableblockpos, false);
                        int i2 = column == null ? level.getMinBuildHeight()
                                : column.getHeight(Heightmap.Types.MOTION_BLOCKING, SectionPos.sectionRelative(k1), SectionPos.sectionRelative(j1)) + 1;
                        int j2 = j - l;
                        int k2 = j + l;
                        if (j2 < i2) {
                            j2 = i2;
                        }

                        if (k2 < i2) {
                            k2 = i2;
                        }

                        int l2 = i2;
                        if (i2 < j) {
                            l2 = j;
                        }

                        if (j2 != k2) {
                            // Preserve the historical narrow weather pattern while mixing every wide limb.
                            int seedX = k1.fitsLong() ? (int) k1.lowLimb() : (int) k1.hash();
                            // setSeed also clears the cached Gaussian from the previous column.
                            randomsource.setSeed((long) (seedX * seedX * 3121 + seedX * 45238971 ^ seedZ * seedZ * 418711 + seedZ * 13761));
                            blockpos$mutableblockpos.setY(j2);
                            if (biome.warmEnoughToRain(blockpos$mutableblockpos)) {
                                if (i1 != 0) {
                                    if (i1 >= 0) {
                                        tesselator.end();
                                    }

                                    i1 = 0;
                                    RenderSystem.setShaderTexture(0, RAIN_LOCATION);
                                    bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                                }

                                int i3 = this.ticks + seedX * seedX * 3121 + seedX * 45238971 + seedZ * seedZ * 418711 + seedZ * 13761 & 31;
                                float f2 = -((float) i3 + pPartialTick) / 32.0F * (3.0F + randomsource.nextFloat());
                                double d2 = relativeX;
                                double d4 = relativeZ;
                                float f3 = (float) Math.sqrt(d2 * d2 + d4 * d4) / (float) l;
                                float f4 = ((1.0F - f3 * f3) * 0.5F + 0.5F) * f;
                                blockpos$mutableblockpos.setY(l2);
                                int j3 = getLightColor(level, blockpos$mutableblockpos);
                                bufferbuilder.vertex(relativeX - d0, weatherCamera.relativeY(k2), relativeZ - d1).uv(0.0F, (float) j2 * 0.25F + f2).color(1.0F, 1.0F, 1.0F, f4).uv2(j3).endVertex();
                                bufferbuilder.vertex(relativeX + d0, weatherCamera.relativeY(k2), relativeZ + d1).uv(1.0F, (float) j2 * 0.25F + f2).color(1.0F, 1.0F, 1.0F, f4).uv2(j3).endVertex();
                                bufferbuilder.vertex(relativeX + d0, weatherCamera.relativeY(j2), relativeZ + d1).uv(1.0F, (float) k2 * 0.25F + f2).color(1.0F, 1.0F, 1.0F, f4).uv2(j3).endVertex();
                                bufferbuilder.vertex(relativeX - d0, weatherCamera.relativeY(j2), relativeZ - d1).uv(0.0F, (float) k2 * 0.25F + f2).color(1.0F, 1.0F, 1.0F, f4).uv2(j3).endVertex();
                            } else {
                                if (i1 != 1) {
                                    if (i1 >= 0) {
                                        tesselator.end();
                                    }

                                    i1 = 1;
                                    RenderSystem.setShaderTexture(0, SNOW_LOCATION);
                                    bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                                }

                                float f5 = -((float) (this.ticks & 511) + pPartialTick) / 512.0F;
                                float f6 = (float) (randomsource.nextDouble() + (double) f1 * 0.01D * (double) ((float) randomsource.nextGaussian()));
                                float f7 = (float) (randomsource.nextDouble() + (double) (f1 * (float) randomsource.nextGaussian()) * 0.001D);
                                double d3 = relativeX;
                                double d5 = relativeZ;
                                float f8 = (float) Math.sqrt(d3 * d3 + d5 * d5) / (float) l;
                                float f9 = ((1.0F - f8 * f8) * 0.3F + 0.5F) * f;
                                blockpos$mutableblockpos.setY(l2);
                                int k3 = getLightColor(level, blockpos$mutableblockpos);
                                int l3 = k3 >> 16 & '\uffff';
                                int i4 = k3 & '\uffff';
                                int j4 = (l3 * 3 + 240) / 4;
                                int k4 = (i4 * 3 + 240) / 4;
                                bufferbuilder.vertex(relativeX - d0, weatherCamera.relativeY(k2), relativeZ - d1).uv(0.0F + f6, (float) j2 * 0.25F + f5 + f7).color(1.0F, 1.0F, 1.0F, f9).uv2(k4, j4).endVertex();
                                bufferbuilder.vertex(relativeX + d0, weatherCamera.relativeY(k2), relativeZ + d1).uv(1.0F + f6, (float) j2 * 0.25F + f5 + f7).color(1.0F, 1.0F, 1.0F, f9).uv2(k4, j4).endVertex();
                                bufferbuilder.vertex(relativeX + d0, weatherCamera.relativeY(j2), relativeZ + d1).uv(1.0F + f6, (float) k2 * 0.25F + f5 + f7).color(1.0F, 1.0F, 1.0F, f9).uv2(k4, j4).endVertex();
                                bufferbuilder.vertex(relativeX - d0, weatherCamera.relativeY(j2), relativeZ - d1).uv(0.0F + f6, (float) k2 * 0.25F + f5 + f7).color(1.0F, 1.0F, 1.0F, f9).uv2(k4, j4).endVertex();
                            }
                        }
                    }
                }
            }

            if (i1 >= 0) {
                tesselator.end();
            }

            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            pLightTexture.turnOffLightLayer();
        }
    }

    private static Int1088 prepareWeatherAxis(Int1088 base, @Nullable Int1088 previous, Int1088[] columns) {
        if (!base.equals(previous)) {
            for (int offset = -RAIN_RADIUS; offset <= RAIN_RADIUS; ++offset) {
                columns[offset + RAIN_RADIUS] = WorldBounds.addBlockOffset(base, offset);
            }
        }
        return base;
    }

    public void tickRain(Camera pCamera) {
        float f = this.minecraft.level.getRainLevel(1.0F) / (Minecraft.useFancyGraphics() ? 1.0F : 2.0F);
        if (!(f <= 0.0F)) {
            RandomSource randomsource = RandomSource.create((long) this.ticks * 312987231L);
            LevelReader levelreader = this.minecraft.level;
            BlockPos blockpos = pCamera.getBlockPosition();
            BlockPos blockpos1 = null;
            int i = (int) (100.0F * f * f) / (this.minecraft.options.particles().get() == ParticleStatus.DECREASED ? 2 : 1);

            for (int j = 0; j < i; ++j) {
                int k = randomsource.nextInt(21) - 10;
                int l = randomsource.nextInt(21) - 10;
                BlockPos blockpos2 = levelreader.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, blockpos.offset(k, 0, l));
                Biome biome = levelreader.getBiome(blockpos2).value();
                if (blockpos2.getY() > levelreader.getMinBuildHeight()
                        && blockpos2.getY() <= blockpos.getY() + 10
                        && blockpos2.getY() >= blockpos.getY() - 10
                        && biome.getPrecipitation() == Biome.Precipitation.RAIN
                        && biome.warmEnoughToRain(blockpos2)) {
                    blockpos1 = blockpos2.below();
                    if (this.minecraft.options.particles().get() == ParticleStatus.MINIMAL) {
                        break;
                    }

                    double d0 = randomsource.nextDouble();
                    double d1 = randomsource.nextDouble();
                    BlockState blockstate = levelreader.getBlockState(blockpos1);
                    FluidState fluidstate = levelreader.getFluidState(blockpos1);
                    VoxelShape voxelshape = blockstate.getCollisionShape(levelreader, blockpos1);
                    double d2 = voxelshape.max(Direction.Axis.Y, d0, d1);
                    double d3 = (double) fluidstate.getHeight(levelreader, blockpos1);
                    double d4 = Math.max(d2, d3);
                    ParticleOptions particleoptions = !fluidstate.is(FluidTags.LAVA) && !blockstate.is(Blocks.MAGMA_BLOCK) && !CampfireBlock.isLitCampfire(blockstate) ? ParticleTypes.RAIN : ParticleTypes.SMOKE;
                    this.minecraft.level.addParticle(particleoptions, SectorVec3.fromBlockAndFraction(blockpos1.getX(), d0, (double) blockpos1.getY() + d4, blockpos1.getZ(), d1), 0.0D, 0.0D, 0.0D);
                }
            }

            if (blockpos1 != null && randomsource.nextInt(3) < this.rainSoundTime++) {
                this.rainSoundTime = 0;
                if (blockpos1.getY() > blockpos.getY() + 1 && levelreader.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, blockpos).getY() > Mth.floor((float) blockpos.getY())) {
                    this.minecraft.level.playLocalSound(blockpos1, SoundEvents.WEATHER_RAIN_ABOVE, SoundSource.WEATHER, 0.1F, 0.5F, false);
                } else {
                    this.minecraft.level.playLocalSound(blockpos1, SoundEvents.WEATHER_RAIN, SoundSource.WEATHER, 0.2F, 1.0F, false);
                }
            }
        }
    }

    public void close() {
        this.finishTerrainWalk();
        this.closeGpuWeather();
        this.closeGpuTerrain();
        if (this.viewArea != null) {
            this.viewArea.releaseAllBuffers();
            this.viewArea = null;
        }
        if (this.chunkRenderDispatcher != null) {
            this.chunkRenderDispatcher.dispose();
            this.chunkRenderDispatcher = null;
        }
        if (this.chunkBufferArena != null) {
            this.chunkBufferArena.close();
            this.chunkBufferArena = null;
        }
        if (this.entityEffect != null) {
            this.entityEffect.close();
        }

        if (this.transparencyChain != null) {
            this.transparencyChain.close();
        }
    }

    public boolean isChunkArenaEnabled() {
        RenderSystem.assertOnRenderThread();
        if (Boolean.getBoolean("minecraft.disableChunkArena") || !GL.getCapabilities().OpenGL43) {
            if (!this.warnedChunkArenaUnavailable) {
                LOGGER.warn("\n"
                        + "************************************************************\n"
                        + "* CHUNK BUFFER ARENA IS UNAVAILABLE                       *\n"
                        + "* OpenGL 4.3 is required (or arena explicitly disabled).   *\n"
                        + "* Using the legacy per-chunk buffer renderer instead.      *\n"
                        + "* This is expected on macOS and may reduce performance.    *\n"
                        + "************************************************************");
                this.warnedChunkArenaUnavailable = true;
            }
            return false;
        }
        if (this.chunkBufferArena == null) this.chunkBufferArena = new ChunkBufferArena();
        return true;
    }

    public ChunkBufferArena.Slice uploadChunkBuffer(BufferBuilder.RenderedBuffer source, ChunkBufferArena.Slice old) {
        RenderSystem.assertOnRenderThread();
        try {
            if (!this.isChunkArenaEnabled()) throw new IllegalStateException("Chunk buffer arena is not supported");
            return this.chunkBufferArena.upload(source, old);
        } finally {
            source.release();
        }
    }

    public void releaseChunkBuffer(ChunkBufferArena.Slice slice) {
        RenderSystem.assertOnRenderThread();
        if (this.chunkBufferArena != null) this.chunkBufferArena.release(slice);
    }

    public boolean hasGpuTerrain() {
        return this.gpuTerrain != null;
    }

    public void queueTerrainSectionUpdate(ChunkRenderDispatcher.RenderChunk chunk) {
        if (this.hasGpuTerrain()) this.terrainSectionUpdates.add(chunk);
    }

    public void refreshBlockEntityModel(BlockPos pos) {
        if (this.gpuBlockEntities != null && this.viewArea != null) {
            this.queueBlockEntitySection(pos);
            // The other half of a bed/double chest can retain this block's light or lid state.
            int x = (int) pos.xLow() & 15, z = (int) pos.zLow() & 15;
            if (x == 0) this.queueBlockEntitySection(pos.relative(Direction.WEST));
            if (x == 15) this.queueBlockEntitySection(pos.relative(Direction.EAST));
            if (z == 0) this.queueBlockEntitySection(pos.relative(Direction.NORTH));
            if (z == 15) this.queueBlockEntitySection(pos.relative(Direction.SOUTH));
        }
    }

    private void queueBlockEntitySection(BlockPos pos) {
        var chunk = this.viewArea.getPublishedRenderChunkAt(pos);
        if (chunk != null) this.queueTerrainSectionUpdate(chunk);
    }

    public void updateBlockEntityAnimation(BlockEntity entity, float a, float b, float c) {
        if (this.gpuBlockEntities == null) return;
        if (entity instanceof LidBlockEntity) this.gpuBlockEntities.updateChest(entity, a, b);
        else this.gpuBlockEntities.updateAnimation(entity, a, b, c);
    }

    public void queueDirtyTerrainSection(ChunkRenderDispatcher.RenderChunk chunk) {
        if (this.hasGpuTerrain()) this.dirtyTerrainUpdates.add(chunk);
    }

    public void onTerrainChunkUnloaded(ClientLevel level, ChunkPos pos) {
        if (this.level == level && this.viewArea != null && this.hasGpuTerrain()) {
            this.viewArea.invalidateTerrainColumn(pos);
            this.needsFullRenderChunkUpdate = true;
        }
    }

    public void invalidateWeatherColumn(ClientLevel level, BlockPos pos) {
        if (this.level == level && this.gpuWeather != null) this.weatherCache.invalidateColumn(pos.getX(), pos.getZ());
    }

    public void invalidateWeatherChunk(ClientLevel level, ChunkPos pos) {
        // The biome zoom can select samples from a neighboring chunk.
        if (this.level == level && this.gpuWeather != null) this.weatherCache.invalidateChunk(pos, 2);
    }

    public void invalidateWeatherLight(ClientLevel level, SectionPos pos) {
        if (this.level == level && this.gpuWeather != null) this.weatherCache.invalidateChunk(pos.chunk(), 0);
    }

    public void invalidateWeatherViewEdge(ClientLevel level, Int1088 centerX, Int1088 centerZ, int radius) {
        if (this.level == level && this.gpuWeather != null) this.weatherCache.invalidateAtViewEdge(centerX, centerZ, radius);
    }

    private void closeGpuWeather() {
        this.weatherCache.invalidate();
        if (this.gpuWeather != null) {
            this.gpuWeather.close();
            this.gpuWeather = null;
        }
    }

    private void closeGpuTerrain() {
        if (this.gpuModels != null) {
            this.gpuModels.close();
            this.gpuModels = null;
        }
        this.closeGpuBlockEntities();
        GpuTerrainPipeline pipeline = this.gpuTerrain;
        this.gpuTerrain = null;
        if (pipeline != null) pipeline.close();
        this.gpuTerrainFrame = false;
        this.terrainSectionUpdates.clear();
        this.dirtyTerrainUpdates.clear();
        this.dirtyTerrainTiles.clear();
        this.dirtyTerrainMembership.clear();
        this.legacyBlockEntities.clear();
        this.translucentSections.clear();
    }

    private void closeGpuBlockEntities() {
        if (this.gpuBlockEntities != null) {
            this.gpuBlockEntities.close();
            this.gpuBlockEntities = null;
        }
        this.retainedBlockEntities.clear();
        this.retainedSignText.clear();
    }

    public void onResourceManagerReload(ResourceManager pResourceManager) {
        this.closeGpuWeather();
        this.builtInTerrainShaders = usesBuiltInTerrainShaders(pResourceManager);
        this.builtInModelShaders = this.builtInTerrainShaders && usesBuiltInModelShaders(pResourceManager);
        this.builtInBlockEntityShaders = this.builtInModelShaders && usesBuiltInEntityShader(pResourceManager, "entity_no_outline");
        if (this.gpuModels != null) {
            this.gpuModels.close();
            this.gpuModels = null;
        }
        this.closeGpuBlockEntities();
        if (this.hasGpuTerrain() && this.viewArea != null) Collections.addAll(this.terrainSectionUpdates, this.viewArea.chunks);
        this.initOutline();
        if (Minecraft.useShaderTransparency()) {
            this.initTransparency();
        }
    }

    private void prepareGpuBlockEntities() {
        if (this.gpuBlockEntities != null || !this.gpuTerrainFrame || !this.builtInBlockEntityShaders
                || DISABLE_GPU_MODELS || this.warnedGpuBlockEntitiesUnavailable) return;
        try {
            this.gpuBlockEntities = new GpuBlockEntityBatch();
            this.terrainSectionUpdates.addAll(this.legacyBlockEntities.keySet());
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to initialize retained GPU block entities; using CPU block entity rendering", failure);
            this.warnedGpuBlockEntitiesUnavailable = true;
        }
    }

    private static boolean usesBuiltInModelShaders(ResourceManager resources) {
        for (String type : List.of("entity_solid", "entity_cutout", "entity_cutout_no_cull")) {
            if (!usesBuiltInEntityShader(resources, type)) return false;
        }
        return true;
    }

    private static boolean usesBuiltInEntityShader(ResourceManager resources, String type) {
        for (String extension : List.of(".json", ".vsh", ".fsh")) {
            if (!isDefaultTerrainResource(resources, "shaders/core/rendertype_" + type + extension)) return false;
        }
        return true;
    }

    @Nullable
    private GpuModelBatch modelBatch(boolean captured) {
        if (!this.gpuTerrainFrame || captured || !this.builtInModelShaders || DISABLE_GPU_MODELS || this.warnedGpuModelsUnavailable) return null;
        if (this.gpuModels == null) {
            try {
                this.gpuModels = new GpuModelBatch();
            } catch (RuntimeException failure) {
                LOGGER.warn("Unable to initialize GPU model batching; using CPU model rendering", failure);
                this.warnedGpuModelsUnavailable = true;
            }
        }
        return this.gpuModels;
    }

    private static boolean usesBuiltInTerrainShaders(ResourceManager resources) {
        // Hi-Z assumes these shaders project the uploaded mesh bounds without
        // vertex displacement or a custom depth convention.
        for (String layer : List.of("solid", "cutout_mipped", "cutout", "translucent", "tripwire")) {
            for (String extension : List.of(".json", ".vsh", ".fsh")) {
                if (!isDefaultTerrainResource(resources, "shaders/core/rendertype_" + layer + extension)) return false;
            }
        }
        return isDefaultTerrainResource(resources, "shaders/include/fog.glsl")
                && isDefaultTerrainResource(resources, "shaders/include/light.glsl");
    }

    private static boolean isDefaultTerrainResource(ResourceManager resources, String path) {
        return resources.getResource(new ResourceLocation(path)).map(resource -> resource.sourcePackId().equals("Default")).orElse(false);
    }

    public void initOutline() {
        if (this.entityEffect != null) {
            this.entityEffect.close();
        }

        ResourceLocation resourcelocation = new ResourceLocation("shaders/post/entity_outline.json");

        try {
            this.entityEffect = new PostChain(this.minecraft.getTextureManager(), this.minecraft.getResourceManager(), this.minecraft.getMainRenderTarget(), resourcelocation);
            this.entityEffect.resize(this.minecraft.getWindow().getWidth(), this.minecraft.getWindow().getHeight());
            this.entityTarget = this.entityEffect.getTempTarget("final");
        } catch (IOException ioexception) {
            LOGGER.warn("Failed to load shader: {}", resourcelocation, ioexception);
            this.entityEffect = null;
            this.entityTarget = null;
        } catch (JsonSyntaxException jsonsyntaxexception) {
            LOGGER.warn("Failed to parse shader: {}", resourcelocation, jsonsyntaxexception);
            this.entityEffect = null;
            this.entityTarget = null;
        }
    }

    private void initTransparency() {
        this.deinitTransparency();
        ResourceLocation resourcelocation = new ResourceLocation("shaders/post/transparency.json");

        try {
            PostChain postchain = new PostChain(this.minecraft.getTextureManager(), this.minecraft.getResourceManager(), this.minecraft.getMainRenderTarget(), resourcelocation);
            postchain.resize(this.minecraft.getWindow().getWidth(), this.minecraft.getWindow().getHeight());
            RenderTarget rendertarget1 = postchain.getTempTarget("translucent");
            RenderTarget rendertarget2 = postchain.getTempTarget("itemEntity");
            RenderTarget rendertarget3 = postchain.getTempTarget("particles");
            RenderTarget rendertarget4 = postchain.getTempTarget("weather");
            RenderTarget rendertarget = postchain.getTempTarget("clouds");
            this.transparencyChain = postchain;
            this.translucentTarget = rendertarget1;
            this.itemEntityTarget = rendertarget2;
            this.particlesTarget = rendertarget3;
            this.weatherTarget = rendertarget4;
            this.cloudsTarget = rendertarget;
        } catch (Exception exception) {
            String s = exception instanceof JsonSyntaxException ? "parse" : "load";
            String s1 = "Failed to " + s + " shader: " + resourcelocation;
            LevelRenderer.TransparencyShaderException levelrenderer$transparencyshaderexception = new LevelRenderer.TransparencyShaderException(s1, exception);
            if (this.minecraft.getResourcePackRepository().getSelectedIds().size() > 1) {
                Component component =
                        this.minecraft
                                .getResourceManager()
                                .listPacks()
                                .findFirst()
                                .map(p_234256_ -> {
                                    return Component.literal(p_234256_.getName());
                                })
                                .orElse((MutableComponent) null);
                this.minecraft.options.graphicsMode().set(GraphicsStatus.FANCY);
                this.minecraft.clearResourcePacksOnError(levelrenderer$transparencyshaderexception, component);
            } else {
                CrashReport crashreport = this.minecraft.fillReport(new CrashReport(s1, levelrenderer$transparencyshaderexception));
                this.minecraft.options.graphicsMode().set(GraphicsStatus.FANCY);
                this.minecraft.options.save();
                LOGGER.error(LogUtils.FATAL_MARKER, s1, (Throwable) levelrenderer$transparencyshaderexception);
                this.minecraft.emergencySave();
                Minecraft.crash(crashreport);
            }
        }
    }

    private void deinitTransparency() {
        if (this.transparencyChain != null) {
            this.transparencyChain.close();
            this.translucentTarget.destroyBuffers();
            this.itemEntityTarget.destroyBuffers();
            this.particlesTarget.destroyBuffers();
            this.weatherTarget.destroyBuffers();
            this.cloudsTarget.destroyBuffers();
            this.transparencyChain = null;
            this.translucentTarget = null;
            this.itemEntityTarget = null;
            this.particlesTarget = null;
            this.weatherTarget = null;
            this.cloudsTarget = null;
        }
    }

    public void doEntityOutline() {
        if (this.shouldShowEntityOutlines()) {
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            this.entityTarget.blitToScreen(this.minecraft.getWindow().getWidth(), this.minecraft.getWindow().getHeight(), false);
            RenderSystem.disableBlend();
        }
    }

    protected boolean shouldShowEntityOutlines() {
        return !this.minecraft.gameRenderer.isPanoramicMode() && this.entityTarget != null && this.entityEffect != null && this.minecraft.player != null;
    }

    private void createDarkSky() {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferbuilder = tesselator.getBuilder();
        if (this.darkBuffer != null) {
            this.darkBuffer.close();
        }

        this.darkBuffer = new VertexBuffer();
        BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = buildSkyDisc(bufferbuilder, -16.0F);
        this.darkBuffer.bind();
        this.darkBuffer.upload(bufferbuilder$renderedbuffer);
        VertexBuffer.unbind();
    }

    private void createLightSky() {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferbuilder = tesselator.getBuilder();
        if (this.skyBuffer != null) {
            this.skyBuffer.close();
        }

        this.skyBuffer = new VertexBuffer();
        BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = buildSkyDisc(bufferbuilder, 16.0F);
        this.skyBuffer.bind();
        this.skyBuffer.upload(bufferbuilder$renderedbuffer);
        VertexBuffer.unbind();
    }

    private static BufferBuilder.RenderedBuffer buildSkyDisc(BufferBuilder pBuilder, float pY) {
        float f = Math.signum(pY) * 512.0F;
        float f1 = 512.0F;
        RenderSystem.setShader(GameRenderer::getPositionShader);
        pBuilder.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION);
        pBuilder.vertex(0.0D, (double) pY, 0.0D).endVertex();

        for (int i = -180; i <= 180; i += 45) {
            pBuilder.vertex((double) (f * Mth.cos((float) i * ((float) Math.PI / 180F))), (double) pY, (double) (512.0F * Mth.sin((float) i * ((float) Math.PI / 180F)))).endVertex();
        }

        return pBuilder.end();
    }

    private void createStars() {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferbuilder = tesselator.getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionShader);
        if (this.starBuffer != null) {
            this.starBuffer.close();
        }

        this.starBuffer = new VertexBuffer();
        BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = this.drawStars(bufferbuilder);
        this.starBuffer.bind();
        this.starBuffer.upload(bufferbuilder$renderedbuffer);
        VertexBuffer.unbind();
    }

    private BufferBuilder.RenderedBuffer drawStars(BufferBuilder pBuilder) {
        RandomSource randomsource = RandomSource.create(10842L);
        pBuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);

        for (int i = 0; i < 1500; ++i) {
            double d0 = (double) (randomsource.nextFloat() * 2.0F - 1.0F);
            double d1 = (double) (randomsource.nextFloat() * 2.0F - 1.0F);
            double d2 = (double) (randomsource.nextFloat() * 2.0F - 1.0F);
            double d3 = (double) (0.15F + randomsource.nextFloat() * 0.1F);
            double d4 = d0 * d0 + d1 * d1 + d2 * d2;
            if (d4 < 1.0D && d4 > 0.01D) {
                d4 = 1.0D / Math.sqrt(d4);
                d0 *= d4;
                d1 *= d4;
                d2 *= d4;
                double d5 = d0 * 100.0D;
                double d6 = d1 * 100.0D;
                double d7 = d2 * 100.0D;
                double d8 = Math.atan2(d0, d2);
                double d9 = Math.sin(d8);
                double d10 = Math.cos(d8);
                double d11 = Math.atan2(Math.sqrt(d0 * d0 + d2 * d2), d1);
                double d12 = Math.sin(d11);
                double d13 = Math.cos(d11);
                double d14 = randomsource.nextDouble() * Math.PI * 2.0D;
                double d15 = Math.sin(d14);
                double d16 = Math.cos(d14);

                for (int j = 0; j < 4; ++j) {
                    double d17 = 0.0D;
                    double d18 = (double) ((j & 2) - 1) * d3;
                    double d19 = (double) ((j + 1 & 2) - 1) * d3;
                    double d20 = 0.0D;
                    double d21 = d18 * d16 - d19 * d15;
                    double d22 = d19 * d16 + d18 * d15;
                    double d23 = d21 * d12 + 0.0D * d13;
                    double d24 = 0.0D * d12 - d21 * d13;
                    double d25 = d24 * d9 - d22 * d10;
                    double d26 = d22 * d9 + d24 * d10;
                    pBuilder.vertex(d5 + d25, d6 + d23, d7 + d26).endVertex();
                }
            }
        }

        return pBuilder.end();
    }

    public void setLevel(@Nullable ClientLevel pLevel) {
        this.finishTerrainWalk();
        this.closeGpuWeather();
        this.lastCameraBlockX = null;
        this.lastCameraChunkY = Integer.MIN_VALUE;
        this.lastCameraBlockZ = null;
        this.transparentCameraOld = null;
        this.entityRenderDispatcher.setLevel(pLevel);
        this.level = pLevel;
        if (pLevel != null) {
            this.allChanged();
        } else {
            this.closeGpuTerrain();
            if (this.viewArea != null) {
                this.viewArea.releaseAllBuffers();
                this.viewArea = null;
            }

            if (this.chunkRenderDispatcher != null) {
                this.chunkRenderDispatcher.dispose();
            }

            this.chunkRenderDispatcher = null;
            if (this.chunkBufferArena != null) {
                this.chunkBufferArena.close();
                this.chunkBufferArena = null;
            }
            this.globalBlockEntities.clear();
            this.renderChunkStorage.set((LevelRenderer.RenderChunkStorage) null);
            this.renderChunksInFrustum.clear();
            this.visibleRenderChunks.clear();
            this.clearDepthCullingCache();
            this.lastFrustumStorage = null;
            this.lastAppliedFrustum = null;
        }
    }

    public void graphicsChanged() {
        if (Minecraft.useShaderTransparency()) {
            this.initTransparency();
        } else {
            this.deinitTransparency();
        }
    }

    public void allChanged() {
        if (this.level != null) {
            this.finishTerrainWalk();
            this.closeGpuTerrain();
            this.lastCameraBlockX = null;
            this.graphicsChanged();
            this.level.clearTintCaches();
            if (this.chunkRenderDispatcher == null) {
                this.chunkRenderDispatcher = new ChunkRenderDispatcher(this.level, this, Util.backgroundExecutor(), this.minecraft.is64Bit(), this.renderBuffers.fixedBufferPack());
            } else {
                this.chunkRenderDispatcher.setLevel(this.level);
            }

            this.needsFullRenderChunkUpdate = true;
            this.generateClouds = true;
            this.recentlyCompiledChunks.clear();
            ItemBlockRenderTypes.setFancy(Minecraft.useFancyGraphics());
            this.lastViewDistance = this.minecraft.options.getEffectiveRenderDistance();
            if (this.viewArea != null) {
                this.viewArea.releaseAllBuffers();
            }

            this.chunkRenderDispatcher.blockUntilClear();
            synchronized (this.globalBlockEntities) {
                this.globalBlockEntities.clear();
            }

            this.viewArea = new ViewArea(this.chunkRenderDispatcher, this.level, this.minecraft.options.getEffectiveRenderDistance(), this);
            if (this.chunkBufferArena != null && this.builtInTerrainShaders && terrainShadersSupportGpu()
                    && !this.warnedGpuTerrainUnavailable && !Boolean.getBoolean("minecraft.disableGpuTerrain")) {
                try {
                    this.gpuTerrain = new GpuTerrainPipeline(this.chunkBufferArena, this.viewArea.chunkGridSizeX,
                            this.viewArea.chunkGridSizeY, this.viewArea.chunkGridSizeZ);
                    // ViewArea constructed its initially dirty slots before the pipeline existed.
                    Collections.addAll(this.dirtyTerrainUpdates, this.viewArea.chunks);
                } catch (RuntimeException failure) {
                    LOGGER.warn("Unable to initialize GPU terrain culling; using CPU terrain culling", failure);
                    this.warnedGpuTerrainUnavailable = true;
                }
            }

            this.renderChunkStorage.set(this.hasGpuTerrain() ? null : new RenderChunkStorage(this.viewArea.chunks.length));
            this.renderChunksInFrustum.clear();
            this.visibleRenderChunks.clear();
            this.clearDepthCullingCache();
            this.lastFrustumStorage = null;
            this.lastAppliedFrustum = null;
            Entity entity = this.minecraft.getCameraEntity();
            if (entity != null) {
                this.viewArea.repositionCamera(entity.exactPosition());
            }
        }
    }

    private void finishTerrainWalk() {
        if (this.lastFullRenderChunkUpdate != null) {
            try {
                this.lastFullRenderChunkUpdate.get();
            } catch (Exception exception) {
                LOGGER.warn("Full terrain update failed", exception);
            }
            this.lastFullRenderChunkUpdate = null;
        }
    }

    public void resize(int pWidth, int pHeight) {
        this.needsUpdate();
        if (this.entityEffect != null) {
            this.entityEffect.resize(pWidth, pHeight);
        }

        if (this.transparencyChain != null) {
            this.transparencyChain.resize(pWidth, pHeight);
        }
    }

    public String getChunkStatistics() {
        int i = this.viewArea.chunks.length;
        int j = this.countRenderedChunks();
        return String.format(Locale.ROOT, "C: %d/%d %sD: %d, %s", j, i, this.minecraft.smartCull ? "(s) " : "", this.lastViewDistance, this.chunkRenderDispatcher == null ? "null" : this.chunkRenderDispatcher.getStats());
    }

    public ChunkRenderDispatcher getChunkRenderDispatcher() {
        return this.chunkRenderDispatcher;
    }

    public double getTotalChunks() {
        return (double) this.viewArea.chunks.length;
    }

    public double getLastViewDistance() {
        return (double) this.lastViewDistance;
    }

    public int countRenderedChunks() {
        if (this.gpuTerrainFrame) return this.gpuTerrain.visibleSections();
        int i = 0;

        for (LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo : this.visibleRenderChunks) {
            ChunkRenderDispatcher.CompiledChunk compiledChunk = levelrenderer$renderchunkinfo.chunk.getCompiledChunk();
            if (!compiledChunk.hasNoRenderableLayers()) {
                ++i;
            }
        }

        return i;
    }

    public String getEntityStatistics() {
        return "E: " + this.renderedEntities + "/" + this.level.getEntityCount() + ", B: " + this.culledEntities + ", SD: " + this.level.getServerSimulationDistance();
    }

    private void setupRender(Camera pCamera, Frustum pFrustum, boolean pHasCapturedFrustum, boolean pIsSpectator, SectorVec3 drawCamera) {
        Vec3 vec3 = pCamera.getPosition();
        if (this.minecraft.options.getEffectiveRenderDistance() != this.lastViewDistance) {
            this.allChanged();
        }

        this.level.getProfiler().push("camera");
        SectorVec3 camExact = pCamera.exactPosition();
        BlockPos blockpos = pCamera.getBlockPosition();
        Int1088 camBlockX = camExact != null ? camExact.blockX() : Int1088.fromDoubleFloorSaturated(vec3.x);
        int camBlockY = camExact != null ? camExact.blockY() : Mth.floor(vec3.y);
        Int1088 camBlockZ = camExact != null ? camExact.blockZ() : Int1088.fromDoubleFloorSaturated(vec3.z);
        int chunkY = SectionPos.blockToSectionCoord(camBlockY);
        // Compare the original coordinates at the requested grid resolution;
        // only a new view window needs the actual shifted coordinates.
        if (this.lastCameraBlockX == null || !camBlockX.equalsIgnoringLowBits(this.lastCameraBlockX, 4)
                || chunkY != this.lastCameraChunkY || !camBlockZ.equalsIgnoringLowBits(this.lastCameraBlockZ, 4)) {
            this.lastCameraBlockX = camBlockX;
            this.lastCameraChunkY = chunkY;
            this.lastCameraBlockZ = camBlockZ;
            if (camExact != null) this.viewArea.repositionCamera(camExact);
            else this.viewArea.repositionCamera(vec3.x, vec3.z);
        }
        if (camExact != null && camExact.equals(this.exactRenderCameraPosition)) {
            this.chunkRenderDispatcher.setCamera(camExact, this.exactRenderCamera);
        } else {
            this.chunkRenderDispatcher.setCamera(camExact != null ? camExact : SectorVec3.fromApproximate(vec3.x, vec3.y, vec3.z));
        }
        boolean wasGpuTerrainFrame = this.gpuTerrainFrame;
        this.gpuTerrainFrame = this.hasGpuTerrain() && this.builtInTerrainShaders && !this.minecraft.chunkPath && !this.minecraft.chunkVisibility
                && this.viewArea.containsTerrainCamera(drawCamera)
                && this.viewArea.containsTerrainCamera(pFrustum.terrainCamera()) && terrainShadersSupportGpu();
        Entity.setViewScale(Mth.clamp((double) this.lastViewDistance / 8.0D, 1.0D, 2.5D) * this.minecraft.options.entityDistanceScaling().get());
        this.level.getProfiler().popPush("cull");
        this.minecraft.getProfiler().popPush("culling");
        boolean flag = this.minecraft.smartCull;
        if (pIsSpectator && this.level.getBlockState(blockpos).isSolidRender(this.level, blockpos)) {
            flag = false;
        }
        if (flag != this.lastConnectivityCull) {
            this.lastConnectivityCull = flag;
            this.needsFullRenderChunkUpdate = true;
        }
        if (this.gpuTerrainFrame) {
            this.viewArea.updateTerrainView(this.gpuTerrain);
            if (!wasGpuTerrainFrame && this.renderChunkStorage.getAndSet(null) != null) {
                this.recentlyCompiledChunks.clear();
                this.renderChunksInFrustum.clear();
                this.visibleRenderChunks.clear();
                this.lastFrustumStorage = null;
                this.needsFullRenderChunkUpdate = true;
                this.clearDepthCullingCache();
            }
            this.minecraft.getProfiler().pop();
            return;
        }

        int halfSectionY = Math.floorDiv(camBlockY, 8);
        this.needsFullRenderChunkUpdate = this.needsFullRenderChunkUpdate || this.prevCamX == null || !camBlockX.equalsIgnoringLowBits(this.prevCamX, 3)
                || halfSectionY != this.prevCamY || !camBlockZ.equalsIgnoringLowBits(this.prevCamZ, 3);
        this.nextFullUpdateMillis.updateAndGet(p_234309_ -> {
            if (p_234309_ > 0L && System.currentTimeMillis() > p_234309_) {
                this.needsFullRenderChunkUpdate = true;
                return 0L;
            } else {
                return p_234309_;
            }
        });
        this.prevCamX = camBlockX;
        this.prevCamY = halfSectionY;
        this.prevCamZ = camBlockZ;
        this.minecraft.getProfiler().popPush("update");
        RenderChunkStorage storage = this.renderChunkStorage.get();
        if (storage == null) {
            // The GPU path keeps no graph. Seed the CPU fallback immediately
            // so that enabling connectivity debug or changing shaders cannot blank the frame.
            this.needsFullRenderChunkUpdate = false;
            storage = this.buildTerrainWalk(camExact, vec3, blockpos, flag, null);
            this.renderChunkStorage.set(storage);
        } else if (!pHasCapturedFrustum) {
            if (this.needsFullRenderChunkUpdate && (this.lastFullRenderChunkUpdate == null || this.lastFullRenderChunkUpdate.isDone())) {
                this.minecraft.getProfiler().push("full_update_schedule");
                this.needsFullRenderChunkUpdate = false;
                boolean flag1 = flag;
                Object window = this.viewArea.terrainWindow();
                BlockPos cameraBlock = blockpos.immutable();
                RenderChunkStorage previousStorage = storage;
                this.lastFullRenderChunkUpdate =
                        Util.backgroundExecutor()
                                .submit(() -> {
                                    if (this.renderChunkStorage.get() != previousStorage) return;
                                    RenderChunkStorage next = this.buildTerrainWalk(camExact, vec3, cameraBlock, flag1, previousStorage);
                                    // Do not publish into a GPU frame or over a freshly seeded CPU graph.
                                    if (window == this.viewArea.terrainWindow()) this.renderChunkStorage.compareAndSet(previousStorage, next);
                                });
                this.minecraft.getProfiler().pop();
            }

            if (!this.recentlyCompiledChunks.isEmpty()) {
                this.minecraft.getProfiler().push("partial_update");
                storage = this.renderChunkStorage.get();
                Queue<LevelRenderer.RenderChunkInfo> queue = Queues.newArrayDeque();

                ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk;
                while ((chunkrenderdispatcher$renderchunk = this.recentlyCompiledChunks.poll()) != null) {
                    LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo = storage.renderInfoMap.get(chunkrenderdispatcher$renderchunk);
                    if (levelrenderer$renderchunkinfo != null && levelrenderer$renderchunkinfo.chunk == chunkrenderdispatcher$renderchunk
                            && levelrenderer$renderchunkinfo.currentSlot()) {
                        queue.add(levelrenderer$renderchunkinfo);
                    }
                }

                this.updateRenderChunks(storage, camExact, vec3, queue, flag, null);
                if (storage == this.lastFrustumStorage) this.lastFrustumStorage = null;
                this.minecraft.getProfiler().pop();
            }
        }
        storage = this.renderChunkStorage.get();
        if (storage != this.lastFrustumStorage || pFrustum != this.lastAppliedFrustum || pFrustum.version() != this.lastAppliedFrustumVersion) {
            this.applyFrustum(pFrustum, storage);
            this.lastFrustumStorage = storage;
            this.lastAppliedFrustum = pFrustum;
            this.lastAppliedFrustumVersion = pFrustum.version();
        }
        this.minecraft.getProfiler().pop();
    }

    private static boolean terrainShadersSupportGpu() {
        return supportsGpu(GameRenderer.getRendertypeSolidShader()) && supportsGpu(GameRenderer.getRendertypeCutoutMippedShader())
                && supportsGpu(GameRenderer.getRendertypeCutoutShader()) && supportsGpu(GameRenderer.getRendertypeTranslucentShader())
                && supportsGpu(GameRenderer.getRendertypeTripwireShader());
    }

    private static boolean supportsGpu(@Nullable ShaderInstance shader) {
        return shader != null && shader.CHUNK_OFFSET_INSTANCE;
    }

    private RenderChunkStorage buildTerrainWalk(SectorVec3 camera, Vec3 view, BlockPos cameraBlock, boolean connectivityCull,
            @Nullable RenderChunkStorage previousStorage) {
        Queue<RenderChunkInfo> queue = Queues.newArrayDeque();
        this.initializeQueueForFullUpdate(camera, view, cameraBlock, queue);
        RenderChunkStorage storage = new RenderChunkStorage(this.viewArea.chunks.length);
        this.updateRenderChunks(storage, camera, view, queue, connectivityCull, previousStorage);
        return storage;
    }

    private void updateTerrainSections() {
        for (ChunkRenderDispatcher.RenderChunk chunk : this.terrainSectionUpdates) {
            if (!this.terrainSectionUpdates.remove(chunk) || !this.isCurrentTerrainSection(chunk)) continue;
            var compiled = chunk.getCompiledChunk();
            List<BlockEntity> blockEntities = compiled.getRenderableBlockEntities();
            List<BlockEntity> old = this.retainedBlockEntities.remove(chunk);
            if (old != null) for (BlockEntity entity : old) this.gpuBlockEntities.remove(entity);
            this.retainedSignText.remove(chunk);
            List<BlockEntity> retained = null, legacy = null;
            List<SignBlockEntity> text = null;
            if (this.gpuBlockEntities == null) {
                legacy = blockEntities;
            } else for (BlockEntity entity : blockEntities) {
                if (entity.isRemoved()) continue;
                if (!this.destructionProgress.containsKey(entity.getBlockPos()) && this.blockEntityRenderDispatcher.retain(entity, this.gpuBlockEntities, chunk.index)) {
                    if (retained == null) retained = new ArrayList<>();
                    retained.add(entity);
                    if (entity instanceof SignBlockEntity sign && sign.hasText()) {
                        if (text == null) text = new ArrayList<>();
                        text.add(sign);
                    }
                } else {
                    if (legacy == null) legacy = new ArrayList<>();
                    legacy.add(entity);
                }
            }
            if (retained != null) this.retainedBlockEntities.put(chunk, retained);
            if (text != null) this.retainedSignText.put(chunk, text);
            if (legacy == null || legacy.isEmpty()) this.legacyBlockEntities.remove(chunk);
            else this.legacyBlockEntities.put(chunk, legacy);
            this.gpuTerrain.updateSection(chunk, retained != null);
            if (compiled.isEmpty(RenderType.translucent())) this.translucentSections.remove(chunk);
            else this.translucentSections.add(chunk);
        }
    }

    private boolean isCurrentTerrainSection(ChunkRenderDispatcher.RenderChunk chunk) {
        return chunk.index < this.viewArea.chunks.length && this.viewArea.chunks[chunk.index] == chunk;
    }

    private void trackDirtyTerrainSection(ChunkRenderDispatcher.RenderChunk chunk) {
        BlockPos origin = chunk.getOrigin();
        // Loading a column dirties its sections again when its light arrives.
        // Don't hold empty client-cache slots in the per-frame compile candidates.
        boolean pending = chunk.isDirty() && this.level.hasChunkAt(origin);
        DirtyTerrainTile previous = this.dirtyTerrainMembership.get(chunk);
        if (previous != null) {
            if (pending && previous.contains(origin)) return;
            this.dirtyTerrainMembership.remove(chunk);
            previous.sections.remove(chunk);
            if (previous.sections.isEmpty()) this.dirtyTerrainTiles.remove(previous.min);
        }
        if (!pending) return;
        int mask = DirtyTerrainTile.SIZE - 1;
        BlockPos.MutableBlockPos lookup = this.dirtyTerrainTileLookup.setWithOffset(origin, -(origin.xLow() & mask), -(origin.getY() & mask), -(origin.zLow() & mask));
        DirtyTerrainTile tile = this.dirtyTerrainTiles.get(lookup);
        if (tile == null) {
            BlockPos key = lookup.immutable();
            tile = new DirtyTerrainTile(key);
            this.dirtyTerrainTiles.put(key, tile);
        }
        tile.sections.add(chunk);
        this.dirtyTerrainMembership.put(chunk, tile);
    }

    private void applyFrustum(Frustum pFrustum, RenderChunkStorage storage) {
        if (!Minecraft.getInstance().isSameThread()) {
            throw new IllegalStateException("applyFrustum called from wrong thread: " + Thread.currentThread().getName());
        } else {
            this.minecraft.getProfiler().push("apply_frustum");
            this.renderChunksInFrustum.clear();
            this.depthCullingValid = false;

            for (LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo : storage.walk) {
                ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk = levelrenderer$renderchunkinfo.chunk;
                boolean flag = levelrenderer$renderchunkinfo.currentSlot() && chunkrenderdispatcher$renderchunk.isVisible(pFrustum);
                if (flag) {
                    this.renderChunksInFrustum.add(levelrenderer$renderchunkinfo);
                }
            }

            this.minecraft.getProfiler().pop();
        }
    }

    private void clearDepthCullingCache() {
        this.depthCullingValid = false;
        this.depthCandidateCount = 0;
        this.lastDepthFrustum = null;
        Arrays.fill(this.depthCandidates, null);
        Arrays.fill(this.depthMeshes, null);
    }

    private void applyDepthCulling(Frustum frustum, Matrix4f view, Matrix4f projection, boolean captured) {
        this.minecraft.getProfiler().push("depth_culling");
        if (!captured && this.minecraft.smartCull && this.depthCullingValid
                && frustum == this.lastDepthFrustum && frustum.version() == this.lastDepthFrustumVersion
                && this.lastDepthView.equals(view) && this.lastDepthProjection.equals(projection)) {
            int candidate = 0;
            // Only extracted candidates can contribute depth. Empty candidates
            // also matter: a newly finished mesh must invalidate an open frame.
            while (candidate < this.depthCandidateCount
                    && this.depthCandidates[candidate].getOcclusionMesh() == this.depthMeshes[candidate]) ++candidate;
            if (candidate == this.depthCandidateCount) {
                this.minecraft.getProfiler().pop();
                return;
            }
        }
        this.depthCullingValid = false;
        this.depthCandidateCount = 0;
        this.visibleRenderChunks.clear();
        // Captured frusta are a debugging snapshot. The live depth buffer cannot
        // reject that snapshot's sections from a different camera position.
        if (captured || !this.minecraft.smartCull || (this.hasGpuTerrain() && this.builtInTerrainShaders)) {
            this.visibleRenderChunks.addAll(this.renderChunksInFrustum);
            this.minecraft.getProfiler().pop();
            return;
        }
        int count = this.renderChunksInFrustum.size();
        if (count == 0) {
            this.minecraft.getProfiler().pop();
            return;
        }
        this.depthCuller.begin(view, projection, count);
        float[] origins = this.depthCuller.sectionOrigins();
        for (int i = 0; i < count; ++i) {
            ChunkRenderDispatcher.RenderChunk chunk = this.renderChunksInFrustum.get(i).chunk;
            chunk.writeRelativeOrigin(frustum, origins, i * 4);
        }
        this.depthCuller.sortSections();
        // Heapify once, then extract only a small nearby occluder set. Sorting
        // every section costs O(n log n) even when almost nothing can be hidden.
        // Two phases over the same recorded candidates: first only rectangles
        // whose plane passes near the camera, across every popped candidate,
        // then the remaining rectangles nearest-first. A single section's
        // mesh can hold hundreds of rectangles behind its camera-facing
        // surface; rasterizing it whole would exhaust the rectangle budget
        // before neighbouring sections (whose near surfaces may be the ones
        // covering the rest of the screen) are ever reached. Empty sections
        // must not crowd out occluders either, so pops are capped at the
        // tracking-array size rather than at the number rasterized.
        for (int popped = 0; popped < this.depthCandidates.length && this.depthCuller.hasRasterizationBudget(); ++popped) {
            int index = this.depthCuller.nextSection();
            if (index < 0) break;
            LevelRenderer.RenderChunkInfo info = this.renderChunksInFrustum.get(index);
            OcclusionMesh mesh = info.chunk.getOcclusionMesh();
            this.depthCandidates[this.depthCandidateCount] = info.chunk;
            this.depthMeshes[this.depthCandidateCount] = mesh;
            this.depthCandidateIndices[this.depthCandidateCount++] = index;
            if (mesh == OcclusionMesh.EMPTY) continue;
            int offset = index * 4;
            float x = origins[offset], y = origins[offset + 1], z = origins[offset + 2];
            if (this.depthCuller.isSectionVisible(x, y, z)) {
                // Dirty meshes may still be drawn while their replacement builds,
                // but must not hide a newly opened doorway or a broken wall.
                this.depthCuller.rasterize(mesh, x, y, z, 0.0F, DepthOcclusionCuller.NEAR_PLANE_PASS);
            }
        }
        for (int candidate = 0; candidate < this.depthCandidateCount && this.depthCuller.hasRasterizationBudget(); ++candidate) {
            OcclusionMesh mesh = this.depthMeshes[candidate];
            if (mesh == OcclusionMesh.EMPTY) continue;
            int offset = this.depthCandidateIndices[candidate] * 4;
            float x = origins[offset], y = origins[offset + 1], z = origins[offset + 2];
            if (this.depthCuller.isSectionVisible(x, y, z)) {
                this.depthCuller.rasterize(mesh, x, y, z, DepthOcclusionCuller.NEAR_PLANE_PASS, Float.POSITIVE_INFINITY);
            }
        }
        this.lastDepthFrustum = frustum;
        this.lastDepthFrustumVersion = frustum.version();
        this.lastDepthView.load(view);
        this.lastDepthProjection.load(projection);
        this.depthCullingValid = true;
        if (!this.depthCuller.hasDepth()) {
            this.visibleRenderChunks.addAll(this.renderChunksInFrustum);
            this.minecraft.getProfiler().pop();
            return;
        }
        // Preserve the connectivity walk's order for translucent back-to-front drawing.
        for (int i = 0; i < count; ++i) {
            LevelRenderer.RenderChunkInfo info = this.renderChunksInFrustum.get(i);
            int offset = i * 4;
            if (this.depthCuller.isSectionVisible(origins[offset], origins[offset + 1], origins[offset + 2])) this.visibleRenderChunks.add(info);
        }
        this.minecraft.getProfiler().pop();
    }

    private void initializeQueueForFullUpdate(SectorVec3 camExact, Vec3 vec3, BlockPos blockpos, Queue<LevelRenderer.RenderChunkInfo> pInfoQueue) {
        if (camExact != null && !camExact.isInsideWorld()) {
            // Seed only the exposed boundary columns, then use the normal
            // visibility walk to reject sections behind opaque terrain.
            Int1088 lastBlock = WorldBounds.chunkToBlock(WorldBounds.MAX_CHUNK);
            for (ChunkRenderDispatcher.RenderChunk chunk : this.viewArea.chunks) {
                BlockPos origin = chunk.getOrigin();
                Direction inward = null;
                if (camExact.subX() < 0.0D && origin.getX().equals(Int1088.MIN)) inward = Direction.EAST;
                if (camExact.subX() >= 1.0D && origin.getX().equals(lastBlock)) inward = Direction.WEST;
                if (camExact.subZ() < 0.0D && origin.getZ().equals(Int1088.MIN)) inward = Direction.SOUTH;
                if (camExact.subZ() >= 1.0D && origin.getZ().equals(lastBlock)) inward = Direction.NORTH;
                if (inward != null) {
                    pInfoQueue.add(new LevelRenderer.RenderChunkInfo(chunk, inward, 0));
                }
            }
            return;
        }
        ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk = this.viewArea.getRenderChunkAt(blockpos);
        if (chunkrenderdispatcher$renderchunk == null) {
            CameraRelativePosition camerarelativeposition = camExact != null ? CameraRelativePosition.of(camExact) : CameraRelativePosition.of(SectorVec3.fromApproximate(vec3.x, vec3.y, vec3.z));
            boolean flag = blockpos.getY() > this.level.getMinBuildHeight();
            int j = flag ? this.level.getMaxBuildHeight() - 8 : this.level.getMinBuildHeight() + 8;
            Int1088 cameraBlockX = camExact != null ? camExact.blockX() : Int1088.fromDoubleFloorSaturated(vec3.x);
            Int1088 cameraBlockZ = camExact != null ? camExact.blockZ() : Int1088.fromDoubleFloorSaturated(vec3.z);
            Int1088 k = cameraBlockX.shiftRight(4).shiftLeftSaturated(4);
            Int1088 l = cameraBlockZ.shiftRight(4).shiftLeftSaturated(4);
            List<LevelRenderer.RenderChunkInfo> list = Lists.newArrayList();
            BlockPos lookupBase = new BlockPos(k, j, l);
            BlockPos.MutableBlockPos lookupPos = new BlockPos.MutableBlockPos();

            for (long i1 = -this.lastViewDistance; i1 <= this.lastViewDistance; ++i1) {
                for (long j1 = -this.lastViewDistance; j1 <= this.lastViewDistance; ++j1) {
                    ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk1 =
                            this.viewArea.getRenderChunkAt(lookupPos.setWithOffset(lookupBase, SectionPos.sectionToBlockCoord(i1, 8), 0, SectionPos.sectionToBlockCoord(j1, 8)));
                    if (chunkrenderdispatcher$renderchunk1 != null) {
                        list.add(new LevelRenderer.RenderChunkInfo(chunkrenderdispatcher$renderchunk1, (Direction) null, 0));
                    }
                }
            }

            list.sort(
                    Comparator.comparingDouble(p_234303_ -> {
                        BlockPos blockpos1 = p_234303_.chunk.getOrigin();
                        double d0 = camerarelativeposition.relativeX(blockpos1.getX()) + 8.0D;
                        double d1 = camerarelativeposition.relativeY(blockpos1.getY()) + 8.0D;
                        double d2 = camerarelativeposition.relativeZ(blockpos1.getZ()) + 8.0D;
                        return d0 * d0 + d1 * d1 + d2 * d2;
                    }));
            pInfoQueue.addAll(list);
        } else {
            pInfoQueue.add(new LevelRenderer.RenderChunkInfo(chunkrenderdispatcher$renderchunk, (Direction) null, 0));
        }
    }

    public void addRecentlyCompiledChunk(ChunkRenderDispatcher.RenderChunk pRenderChunk) {
        if (!this.gpuTerrainFrame) this.recentlyCompiledChunks.add(pRenderChunk);
    }

    private void updateRenderChunks(
            RenderChunkStorage storage, SectorVec3 camExact, Vec3 pViewVector, Queue<LevelRenderer.RenderChunkInfo> pInfoQueue, boolean pShouldCull,
            @Nullable RenderChunkStorage previousStorage) {
        RenderInfoMap pInfoMap = storage.renderInfoMap;
        int i = 16;
        Int1088 cameraBlockX = camExact != null ? camExact.blockX() : Int1088.fromDoubleFloorSaturated(pViewVector.x);
        int cameraBlockY = camExact != null ? camExact.blockY() : Mth.floor(pViewVector.y);
        Int1088 cameraBlockZ = camExact != null ? camExact.blockZ() : Int1088.fromDoubleFloorSaturated(pViewVector.z);
        Int1088 cameraSectionX = cameraBlockX.shiftRight(4).shiftLeftSaturated(4);
        int cameraSectionY = cameraBlockY - Math.floorMod(cameraBlockY, 16);
        Int1088 cameraSectionZ = cameraBlockZ.shiftRight(4).shiftLeftSaturated(4);
        BlockPos blockpos = new BlockPos(cameraSectionX, cameraSectionY, cameraSectionZ);
        BlockPos blockpos1 = blockpos.offset(8, 8, 8);
        BlockPos.MutableBlockPos traversalBlock = new BlockPos.MutableBlockPos();
        SectorVec3 traversalCamera = camExact != null ? camExact : SectorVec3.fromApproximate(pViewVector.x, pViewVector.y, pViewVector.z);

        // Mark roots before visiting their neighbors too. Otherwise a walk can
        // rediscover its seed and enqueue it again.
        for (LevelRenderer.RenderChunkInfo root : pInfoQueue) {
            pInfoMap.put(root.chunk, root);
        }

        while (!pInfoQueue.isEmpty()) {
            // A full fallback update can overlap a switch back to the GPU path.
            if (previousStorage != null && this.renderChunkStorage.get() != previousStorage) return;
            LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo = pInfoQueue.poll();
            ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk = levelrenderer$renderchunkinfo.chunk;
            if (!levelrenderer$renderchunkinfo.currentSlot()) continue;
            if (!levelrenderer$renderchunkinfo.visited) {
                storage.walk.add(levelrenderer$renderchunkinfo);
                levelrenderer$renderchunkinfo.visited = true;
            }
            ChunkRenderDispatcher.CompiledChunk compiledChunk = pShouldCull && levelrenderer$renderchunkinfo.hasSourceDirections()
                    ? chunkrenderdispatcher$renderchunk.getCompiledChunk()
                    : null;
            int sourceFaceMask = compiledChunk != null ? levelrenderer$renderchunkinfo.getOppositeSourceDirections() : 0;
            BlockPos chunkOrigin = chunkrenderdispatcher$renderchunk.getOrigin();
            boolean flag =
                    WorldBounds.distance(chunkOrigin.getX(), blockpos.getX()) > 60.0D
                            || Math.abs(chunkOrigin.getY() - blockpos.getY()) > 60
                            || WorldBounds.distance(chunkOrigin.getZ(), blockpos.getZ()) > 60.0D;

            for (Direction direction : DIRECTIONS) {
                ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk1 = this.getRelativeFrom(blockpos, chunkrenderdispatcher$renderchunk, direction);
                if (chunkrenderdispatcher$renderchunk1 != null && (!pShouldCull || !levelrenderer$renderchunkinfo.hasDirection(direction.getOpposite()))) {
                    if (compiledChunk != null) {
                        if (!compiledChunk.facesCanSeeAny(sourceFaceMask, direction)) {
                            continue;
                        }
                    }

                    if (pShouldCull && flag) {
                        BlockPos neighbor = chunkrenderdispatcher$renderchunk1.getOrigin();
                        Int1088 x = neighbor.getX(), z = neighbor.getZ();
                        int y = neighbor.getY();
                        Direction.Axis axis = direction.getAxis();
                        int cornerX = cornerOffset(axis == Direction.Axis.X, blockpos1.getX().compareTo(x));
                        int cornerY = cornerOffset(axis == Direction.Axis.Y, Integer.compare(blockpos1.getY(), y));
                        int cornerZ = cornerOffset(axis == Direction.Axis.Z, blockpos1.getZ().compareTo(z));
                        double traversalX = relativeSectionCorner(x, traversalCamera.blockX(), cornerX) - traversalCamera.subX();
                        double traversalY = WorldBounds.addSaturated(y, cornerY) - traversalCamera.y();
                        double traversalZ = relativeSectionCorner(z, traversalCamera.blockZ(), cornerZ) - traversalCamera.subZ();
                        double length = Math.sqrt(traversalX * traversalX + traversalY * traversalY + traversalZ * traversalZ);
                        double stepX = length < 1.0E-4D ? 0.0D : (-traversalX / length) * CEILED_SECTION_DIAGONAL;
                        double stepY = length < 1.0E-4D ? 0.0D : (-traversalY / length) * CEILED_SECTION_DIAGONAL;
                        double stepZ = length < 1.0E-4D ? 0.0D : (-traversalZ / length) * CEILED_SECTION_DIAGONAL;
                        boolean flag2 = true;

                        while (traversalX * traversalX + traversalY * traversalY + traversalZ * traversalZ > 3600.0D) {
                            traversalX += stepX;
                            traversalY += stepY;
                            traversalZ += stepZ;
                            double worldY = traversalCamera.y() + traversalY;
                            if (worldY > (double) this.level.getMaxBuildHeight() || worldY < (double) this.level.getMinBuildHeight()) {
                                break;
                            }

                            traversalCamera.blockPositionAfterOffset(traversalX, traversalY, traversalZ, traversalBlock);
                            ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk2 = this.viewArea.getRenderChunkAt(traversalBlock);
                            if (chunkrenderdispatcher$renderchunk2 == null || pInfoMap.get(chunkrenderdispatcher$renderchunk2) == null) {
                                flag2 = false;
                                break;
                            }
                        }

                        if (!flag2) {
                            continue;
                        }
                    }

                    LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo1 = pInfoMap.get(chunkrenderdispatcher$renderchunk1);
                    if (levelrenderer$renderchunkinfo1 != null) {
                        levelrenderer$renderchunkinfo1.addSourceDirection(direction);
                    } else if (!chunkrenderdispatcher$renderchunk1.hasAllNeighbors()) {
                        if (!this.closeToBorder(blockpos, chunkrenderdispatcher$renderchunk)) {
                            this.nextFullUpdateMillis.set(System.currentTimeMillis() + 500L);
                        }
                    } else {
                        LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo2 = new LevelRenderer.RenderChunkInfo(chunkrenderdispatcher$renderchunk1, direction, levelrenderer$renderchunkinfo.step + 1);
                        levelrenderer$renderchunkinfo2.setDirections(levelrenderer$renderchunkinfo.directions, direction);
                        pInfoQueue.add(levelrenderer$renderchunkinfo2);
                        pInfoMap.put(chunkrenderdispatcher$renderchunk1, levelrenderer$renderchunkinfo2);
                    }
                }
            }
        }
    }

    private static int cornerOffset(boolean alongDirection, int cameraComparison) {
        return (alongDirection ? cameraComparison > 0 : cameraComparison < 0) ? 16 : 0;
    }

    static double relativeSectionCorner(Int1088 block, Int1088 camera, int offset) {
        long relative = WorldBounds.signedDifferenceAsLong(block, camera);
        if (offset == 0) return (double) relative;
        // In the view ring this difference is small. Preserve the exact order
        // of saturation and subtraction for stale or unusually distant slots.
        if (relative < -WorldBounds.MAX_SAFE_LOCAL_SPAN || relative > WorldBounds.MAX_SAFE_LOCAL_SPAN) {
            return WorldBounds.signedDifference(block.addSaturated(offset), camera);
        }
        long applied = Long.compareUnsigned(block.lowLimb(), -1L - offset) <= 0 ? offset : WorldBounds.clampMaxBlockOffset(block, offset);
        return (double) (relative + applied);
    }

    @Nullable
    private ChunkRenderDispatcher.RenderChunk getRelativeFrom(BlockPos pCameraChunkPos, ChunkRenderDispatcher.RenderChunk pRenderChunk, Direction pFacing) {
        BlockPos blockpos = pRenderChunk.getRelativeOrigin(pFacing);
        double viewDiameter = (double) this.lastViewDistance * 16.0D;
        if (WorldBounds.distance(pCameraChunkPos.getX(), blockpos.getX()) > viewDiameter) {
            return null;
        } else if (Math.abs(pCameraChunkPos.getY() - blockpos.getY()) <= viewDiameter && blockpos.getY() >= this.level.getMinBuildHeight() && blockpos.getY() < this.level.getMaxBuildHeight()) {
            return WorldBounds.distance(pCameraChunkPos.getZ(), blockpos.getZ()) > viewDiameter ? null : this.viewArea.getRenderChunkAt(blockpos);
        } else {
            return null;
        }
    }

    private boolean closeToBorder(BlockPos pPos, ChunkRenderDispatcher.RenderChunk pChunk) {
        ChunkPos cameraChunk = pPos.chunkPosition();
        ChunkPos renderChunk = pChunk.getOrigin().chunkPosition();
        return !ChunkMap.isChunkInRange(renderChunk.x(), renderChunk.z(), cameraChunk.x(), cameraChunk.z(), this.lastViewDistance - 2);
    }

    private void captureFrustum(Matrix4f pViewMatrix, Matrix4f pProjectionMatrix, double pCamX, double pCamY, double pCamZ, Frustum pFrustum) {
        this.capturedFrustum = pFrustum;
        Camera camera = this.minecraft.gameRenderer.getMainCamera();
        this.exactFrustumPosition = camera.exactPosition() != null ? camera.exactPosition() : SectorVec3.fromApproximate(pCamX, pCamY, pCamZ);
        this.capturedFrustum.prepare(camera);
        Matrix4f matrix4f = pProjectionMatrix.copy();
        matrix4f.multiply(pViewMatrix);
        matrix4f.invert();
        this.frustumPoints[0] = new Vector4f(-1.0F, -1.0F, -1.0F, 1.0F);
        this.frustumPoints[1] = new Vector4f(1.0F, -1.0F, -1.0F, 1.0F);
        this.frustumPoints[2] = new Vector4f(1.0F, 1.0F, -1.0F, 1.0F);
        this.frustumPoints[3] = new Vector4f(-1.0F, 1.0F, -1.0F, 1.0F);
        this.frustumPoints[4] = new Vector4f(-1.0F, -1.0F, 1.0F, 1.0F);
        this.frustumPoints[5] = new Vector4f(1.0F, -1.0F, 1.0F, 1.0F);
        this.frustumPoints[6] = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);
        this.frustumPoints[7] = new Vector4f(-1.0F, 1.0F, 1.0F, 1.0F);

        for (int i = 0; i < 8; ++i) {
            this.frustumPoints[i].transform(matrix4f);
            this.frustumPoints[i].perspectiveDivide();
        }
    }

    public void prepareCullFrustum(PoseStack pPoseStack, Vec3 pCameraPos, Matrix4f pProjectionMatrix) {
        Matrix4f matrix4f = pPoseStack.last().pose();
        double d0 = pCameraPos.x();
        double d1 = pCameraPos.y();
        double d2 = pCameraPos.z();
        // A captured frustum is a frozen snapshot; only reuse the live one.
        if (this.cullingFrustum == null || this.cullingFrustum == this.capturedFrustum) {
            this.cullingFrustum = new Frustum(matrix4f, pProjectionMatrix);
        } else {
            this.cullingFrustum.update(matrix4f, pProjectionMatrix);
        }
        Camera camera = this.minecraft.gameRenderer.getMainCamera();
        if (camera.getExactPosition() != null) {
            this.cullingFrustum.prepare(camera);
        } else {
            this.cullingFrustum.prepare(d0, d1, d2);
        }
    }

    public void renderLevel(PoseStack pPoseStack, float pPartialTick, long pFinishNanoTime, boolean pRenderBlockOutline, Camera pCamera, GameRenderer pGameRenderer, LightTexture pLightTexture, Matrix4f pProjectionMatrix) {
        RenderSystem.setShaderGameTime(this.level.getGameTime(), pPartialTick);
        this.blockEntityRenderDispatcher.prepare(this.level, pCamera, this.minecraft.hitResult);
        this.entityRenderDispatcher.prepare(this.level, pCamera, this.minecraft.crosshairPickEntity);
        ProfilerFiller profilerfiller = this.level.getProfiler();
        profilerfiller.popPush("light_update_queue");
        this.level.pollLightUpdates();
        profilerfiller.popPush("light_updates");
        boolean flag = this.level.isLightUpdateQueueEmpty();
        this.level.getChunkSource().getLightEngine().runUpdates(Integer.MAX_VALUE, flag, true);
        Vec3 vec3 = pCamera.getPosition();
        double d0 = vec3.x();
        double d1 = vec3.y();
        double d2 = vec3.z();
        SectorVec3 exactPosition = pCamera.getExactPosition();
        if (!Objects.equals(exactPosition, this.exactRenderCameraPosition)) {
            this.exactRenderCamera = exactPosition == null ? null : CameraRelativePosition.of(exactPosition);
            this.exactRenderCameraPosition = exactPosition;
        }
        Matrix4f matrix4f = pPoseStack.last().pose();
        profilerfiller.popPush("culling");
        boolean flag1 = this.capturedFrustum != null;
        Frustum frustum;
        if (flag1) {
            frustum = this.capturedFrustum;
        } else {
            frustum = this.cullingFrustum;
        }

        this.minecraft.getProfiler().popPush("captureFrustum");
        if (this.captureFrustum) {
            this.captureFrustum(matrix4f, pProjectionMatrix, vec3.x, vec3.y, vec3.z, flag1 ? new Frustum(matrix4f, pProjectionMatrix) : frustum);
            this.captureFrustum = false;
        }

        profilerfiller.popPush("clear");
        FogRenderer.setupColor(pCamera, pPartialTick, this.minecraft.level, this.minecraft.options.getEffectiveRenderDistance(), pGameRenderer.getDarkenWorldAmount(pPartialTick));
        FogRenderer.levelFogColor();
        RenderSystem.clear(16640, Minecraft.ON_OSX);
        float f = pGameRenderer.getRenderDistance();
        boolean flag2 = this.minecraft.level.effects().isFoggyAt(Mth.lfloor(d0), Mth.floor(d1)) || this.minecraft.gui.getBossOverlay().shouldCreateWorldFog();
        profilerfiller.popPush("sky");
        RenderSystem.setShader(GameRenderer::getPositionShader);
        this.renderSky(
                pPoseStack,
                pProjectionMatrix,
                pPartialTick,
                pCamera,
                flag2,
                () -> {
                    FogRenderer.setupFog(pCamera, FogRenderer.FogMode.FOG_SKY, f, flag2, pPartialTick);
                });
        profilerfiller.popPush("fog");
        FogRenderer.setupFog(pCamera, FogRenderer.FogMode.FOG_TERRAIN, Math.max(f, 32.0F), flag2, pPartialTick);
        profilerfiller.popPush("terrain_setup");
        SectorVec3 drawCamera = this.exactRenderCameraPosition != null ? this.exactRenderCameraPosition : SectorVec3.fromApproximate(d0, d1, d2);
        this.setupRender(pCamera, frustum, flag1, this.minecraft.player.isSpectator(), drawCamera);
        profilerfiller.popPush("compilechunks");
        this.compileChunks(pCamera, frustum);
        this.prepareGpuBlockEntities();
        if (this.hasGpuTerrain()) this.updateTerrainSections();
        if (this.gpuTerrainFrame) {
            profilerfiller.popPush("terrain_cull_gpu");
            if (this.gpuTerrain.beginFrame()) {
                RenderTarget target = this.minecraft.getMainRenderTarget();
                boolean useHiZ = !DISABLE_TERRAIN_HIZ && !flag1 && this.lastConnectivityCull && this.gpuTerrain.hasDepthSeed()
                        && target.getDepthTextureId() > 0 && target.viewWidth > 0 && target.viewHeight > 0;
                if (useHiZ) {
                    this.gpuTerrain.cull(drawCamera, frustum, matrix4f, pProjectionMatrix, null, true);
                    this.renderChunkLayer(RenderType.solid(), pPoseStack, d0, d1, d2, pProjectionMatrix);
                }
                this.gpuTerrain.cull(drawCamera, frustum, matrix4f, pProjectionMatrix, useHiZ ? target : null, false);
            }
        } else {
            this.applyDepthCulling(frustum, matrix4f, pProjectionMatrix, flag1);
            this.prepareChunkLayerCommands(pCamera, d0, d1, d2);
        }
        profilerfiller.popPush("terrain");
        this.renderChunkLayer(RenderType.solid(), pPoseStack, d0, d1, d2, pProjectionMatrix);
        this.renderChunkLayer(RenderType.cutoutMipped(), pPoseStack, d0, d1, d2, pProjectionMatrix);
        this.renderChunkLayer(RenderType.cutout(), pPoseStack, d0, d1, d2, pProjectionMatrix);
        if (this.level.effects().constantAmbientLight()) {
            Lighting.setupNetherLevel(pPoseStack.last().pose());
        } else {
            Lighting.setupLevel(pPoseStack.last().pose());
        }

        profilerfiller.popPush("entities");
        this.renderedEntities = 0;
        this.culledEntities = 0;
        if (this.itemEntityTarget != null) {
            this.itemEntityTarget.clear(Minecraft.ON_OSX);
            this.itemEntityTarget.copyDepthFrom(this.minecraft.getMainRenderTarget());
            this.minecraft.getMainRenderTarget().bindWrite(false);
        }

        if (this.weatherTarget != null) {
            this.weatherTarget.clear(Minecraft.ON_OSX);
        }

        if (this.shouldShowEntityOutlines()) {
            this.entityTarget.clear(Minecraft.ON_OSX);
            this.minecraft.getMainRenderTarget().bindWrite(false);
        }

        boolean flag3 = false;
        MultiBufferSource.BufferSource multibuffersource$buffersource = this.renderBuffers.bufferSource();
        GpuModelBatch models = this.modelBatch(flag1);
        if (models != null) models.beginFrame();
        Entity localVehicle = this.minecraft.player.getVehicle();

        for (Entity entity : this.level.entitiesForRendering()) {
            if (this.entityRenderDispatcher.shouldRender(entity, frustum, d0, d1, d2) || isLocalVehicle(entity, localVehicle)) {
                BlockPos blockpos = entity.blockPosition();
                if ((this.level.isOutsideBuildHeight(blockpos.getY()) || this.isEntityChunkCompiled(blockpos))
                        && (entity != pCamera.getEntity() || pCamera.isDetached() || pCamera.getEntity() instanceof LivingEntity && ((LivingEntity) pCamera.getEntity()).isSleeping())
                        && (!(entity instanceof LocalPlayer) || pCamera.getEntity() == entity)) {
                    ++this.renderedEntities;
                    if (entity.tickCount == 0) {
                        entity.setOldExactPosition(entity.sectorPosition());
                    }

                    MultiBufferSource multibuffersource;
                    if (this.shouldShowEntityOutlines() && this.minecraft.shouldEntityAppearGlowing(entity)) {
                        flag3 = true;
                        OutlineBufferSource outlinebuffersource = this.renderBuffers.outlineBufferSource();
                        multibuffersource = outlinebuffersource;
                        int i = entity.getTeamColor();
                        int j = 255;
                        int k = i >> 16 & 255;
                        int l = i >> 8 & 255;
                        int i1 = i & 255;
                        outlinebuffersource.setColor(k, l, i1, 255);
                    } else {
                        multibuffersource = models == null ? multibuffersource$buffersource : models.wrap(multibuffersource$buffersource, entity);
                    }

                    this.renderEntity(entity, d0, d1, d2, pPartialTick, pPoseStack, multibuffersource);
                }
            }
        }

        if (models != null) {
            profilerfiller.push("entity_models_gpu");
            models.flush(pProjectionMatrix, this.gpuTerrain);
            profilerfiller.pop();
        }
        multibuffersource$buffersource.endLastBatch();
        this.checkPoseStack(pPoseStack);
        multibuffersource$buffersource.endBatch(RenderType.entitySolid(TextureAtlas.LOCATION_BLOCKS));
        multibuffersource$buffersource.endBatch(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        multibuffersource$buffersource.endBatch(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        multibuffersource$buffersource.endBatch(RenderType.entitySmoothCutout(TextureAtlas.LOCATION_BLOCKS));
        profilerfiller.popPush("blockentities");

        if (this.gpuTerrainFrame && !flag1) {
            if (this.gpuBlockEntities != null) {
                this.gpuBlockEntities.draw(this.gpuTerrain, matrix4f, pProjectionMatrix, pPartialTick, this.level.getGameTime());
                this.renderRetainedSignText(frustum, drawCamera, pPoseStack, multibuffersource$buffersource, d0, d1, d2);
            }
        } else if (this.gpuTerrainFrame) {
            this.renderBlockEntitySections(this.retainedBlockEntities, frustum, pPoseStack, multibuffersource$buffersource, pPartialTick, d0, d1, d2);
        } else {
            for (int i = 0, count = this.renderChunksInFrustum.size(); i < count; ++i) {
                var chunk = this.renderChunksInFrustum.get(i).chunk;
                this.renderSectionBlockEntities(chunk.getCompiledChunk().getRenderableBlockEntities(), pPoseStack, multibuffersource$buffersource, pPartialTick, d0, d1, d2);
            }
        }
        if (this.gpuTerrainFrame) {
            this.renderBlockEntitySections(this.legacyBlockEntities, frustum, pPoseStack, multibuffersource$buffersource, pPartialTick, d0, d1, d2);
        }

        synchronized (this.globalBlockEntities) {
            for (BlockEntity blockentity : this.globalBlockEntities) {
                BlockPos blockpos3 = blockentity.getBlockPos();
                pPoseStack.pushPose();
                this.translateBlockEntityToCamera(pPoseStack, blockpos3, d0, d1, d2);
                this.blockEntityRenderDispatcher.render(blockentity, pPartialTick, pPoseStack, multibuffersource$buffersource);
                pPoseStack.popPose();
            }
        }

        this.checkPoseStack(pPoseStack);
        multibuffersource$buffersource.endBatch(RenderType.solid());
        multibuffersource$buffersource.endBatch(RenderType.endPortal());
        multibuffersource$buffersource.endBatch(RenderType.endGateway());
        multibuffersource$buffersource.endBatch(Sheets.solidBlockSheet());
        multibuffersource$buffersource.endBatch(Sheets.cutoutBlockSheet());
        multibuffersource$buffersource.endFixedBatchIfStarted(Sheets.bedSheet());
        multibuffersource$buffersource.endFixedBatchIfStarted(Sheets.shulkerBoxSheet());
        multibuffersource$buffersource.endFixedBatchIfStarted(Sheets.signSheet());
        multibuffersource$buffersource.endFixedBatchIfStarted(Sheets.chestSheet());
        this.renderBuffers.outlineBufferSource().endOutlineBatch();
        if (flag3) {
            this.entityEffect.process(pPartialTick);
            this.minecraft.getMainRenderTarget().bindWrite(false);
        }

        profilerfiller.popPush("destroyProgress");

        for (Entry<BlockPos, SortedSet<BlockDestructionProgress>> entry : this.destructionProgress.entrySet()) {
            BlockPos blockpos2 = entry.getKey();
            double d3;
            double d4;
            double d5;
            if (this.exactRenderCamera != null) {
                d3 = this.exactRenderCamera.relativeX(blockpos2.getX());
                d4 = this.exactRenderCamera.relativeY(blockpos2.getY());
                d5 = this.exactRenderCamera.relativeZ(blockpos2.getZ());
            } else {
                d3 = CameraRelativePosition.of(SectorVec3.fromApproximate(d0, d1, d2)).relativeX(blockpos2.getX());
                d4 = (double) blockpos2.getY() - d1;
                d5 = CameraRelativePosition.of(SectorVec3.fromApproximate(d0, d1, d2)).relativeZ(blockpos2.getZ());
            }
            if (!(d3 * d3 + d4 * d4 + d5 * d5 > 1024.0D)) {
                SortedSet<BlockDestructionProgress> sortedset1 = entry.getValue();
                if (sortedset1 != null && !sortedset1.isEmpty()) {
                    int k1 = sortedset1.last().getProgress();
                    pPoseStack.pushPose();
                    pPoseStack.translate(d3, d4, d5);
                    PoseStack.Pose posestack$pose = pPoseStack.last();
                    VertexConsumer vertexconsumer1 = new SheetedDecalTextureGenerator(this.renderBuffers.crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(k1)), posestack$pose.pose(), posestack$pose.normal());
                    this.minecraft.getBlockRenderer().renderBreakingTexture(this.level.getBlockState(blockpos2), blockpos2, this.level, pPoseStack, vertexconsumer1);
                    pPoseStack.popPose();
                }
            }
        }

        this.checkPoseStack(pPoseStack);
        HitResult hitresult = this.minecraft.hitResult;
        if (pRenderBlockOutline && hitresult != null && hitresult.getType() == HitResult.Type.BLOCK) {
            profilerfiller.popPush("outline");
            BlockPos blockpos1 = ((BlockHitResult) hitresult).getBlockPos();
            BlockState blockstate = this.level.getBlockState(blockpos1);
            if (!blockstate.isAir() && this.level.getWorldBorder().isWithinBounds(blockpos1)) {
                VertexConsumer vertexconsumer2 = multibuffersource$buffersource.getBuffer(RenderType.lines());
                this.renderHitOutline(pPoseStack, vertexconsumer2, pCamera.getEntity(), d0, d1, d2, blockpos1, blockstate);
            }
        }

        PoseStack posestack = RenderSystem.getModelViewStack();
        posestack.pushPose();
        posestack.mulPoseMatrix(pPoseStack.last().pose());
        RenderSystem.applyModelViewMatrix();
        this.minecraft.debugRenderer.render(pPoseStack, multibuffersource$buffersource, d0, d1, d2);
        posestack.popPose();
        RenderSystem.applyModelViewMatrix();
        multibuffersource$buffersource.endBatch(Sheets.translucentCullBlockSheet());
        multibuffersource$buffersource.endFixedBatchIfStarted(Sheets.bannerSheet());
        multibuffersource$buffersource.endBatch(Sheets.shieldSheet());
        multibuffersource$buffersource.endBatch(RenderType.armorGlint());
        multibuffersource$buffersource.endBatch(RenderType.armorEntityGlint());
        multibuffersource$buffersource.endBatch(RenderType.glint());
        multibuffersource$buffersource.endBatch(RenderType.glintDirect());
        multibuffersource$buffersource.endBatch(RenderType.glintTranslucent());
        multibuffersource$buffersource.endBatch(RenderType.entityGlint());
        multibuffersource$buffersource.endBatch(RenderType.entityGlintDirect());
        multibuffersource$buffersource.endBatch(RenderType.waterMask());
        this.renderBuffers.crumblingBufferSource().endBatch();
        if (this.transparencyChain != null) {
            multibuffersource$buffersource.endBatch(RenderType.lines());
            multibuffersource$buffersource.endBatch();
            this.translucentTarget.clear(Minecraft.ON_OSX);
            this.translucentTarget.copyDepthFrom(this.minecraft.getMainRenderTarget());
            profilerfiller.popPush("translucent");
            this.renderChunkLayer(RenderType.translucent(), pPoseStack, d0, d1, d2, pProjectionMatrix);
            profilerfiller.popPush("string");
            this.renderChunkLayer(RenderType.tripwire(), pPoseStack, d0, d1, d2, pProjectionMatrix);
            this.particlesTarget.clear(Minecraft.ON_OSX);
            this.particlesTarget.copyDepthFrom(this.minecraft.getMainRenderTarget());
            RenderStateShard.PARTICLES_TARGET.setupRenderState();
            profilerfiller.popPush("particles");
            this.minecraft.particleEngine.render(pPoseStack, multibuffersource$buffersource, pLightTexture, pCamera, pPartialTick);
            RenderStateShard.PARTICLES_TARGET.clearRenderState();
        } else {
            profilerfiller.popPush("translucent");
            if (this.translucentTarget != null) {
                this.translucentTarget.clear(Minecraft.ON_OSX);
            }

            this.renderChunkLayer(RenderType.translucent(), pPoseStack, d0, d1, d2, pProjectionMatrix);
            multibuffersource$buffersource.endBatch(RenderType.lines());
            multibuffersource$buffersource.endBatch();
            profilerfiller.popPush("string");
            this.renderChunkLayer(RenderType.tripwire(), pPoseStack, d0, d1, d2, pProjectionMatrix);
            profilerfiller.popPush("particles");
            this.minecraft.particleEngine.render(pPoseStack, multibuffersource$buffersource, pLightTexture, pCamera, pPartialTick);
        }

        posestack.pushPose();
        posestack.mulPoseMatrix(pPoseStack.last().pose());
        RenderSystem.applyModelViewMatrix();
        if (this.minecraft.options.getCloudsType() != CloudStatus.OFF) {
            if (this.transparencyChain != null) {
                this.cloudsTarget.clear(Minecraft.ON_OSX);
                RenderStateShard.CLOUDS_TARGET.setupRenderState();
                profilerfiller.popPush("clouds");
                this.renderClouds(pPoseStack, pProjectionMatrix, pPartialTick, d0, d1, d2);
                RenderStateShard.CLOUDS_TARGET.clearRenderState();
            } else {
                profilerfiller.popPush("clouds");
                RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
                this.renderClouds(pPoseStack, pProjectionMatrix, pPartialTick, d0, d1, d2);
            }
        }

        if (this.transparencyChain != null) {
            RenderStateShard.WEATHER_TARGET.setupRenderState();
            profilerfiller.popPush("weather");
            this.renderSnowAndRain(pLightTexture, pPartialTick, d0, d1, d2);
            //         this.renderWorldBorder(p_109604_);
            RenderStateShard.WEATHER_TARGET.clearRenderState();
            this.transparencyChain.process(pPartialTick);
            this.minecraft.getMainRenderTarget().bindWrite(false);
        } else {
            RenderSystem.depthMask(false);
            profilerfiller.popPush("weather");
            this.renderSnowAndRain(pLightTexture, pPartialTick, d0, d1, d2);
            //         this.renderWorldBorder(p_109604_);
            RenderSystem.depthMask(true);
        }

        this.renderDebug(pCamera);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        posestack.popPose();
        RenderSystem.applyModelViewMatrix();
        FogRenderer.setupNoFog();
    }

    private void checkPoseStack(PoseStack pPoseStack) {
        if (!pPoseStack.clear()) {
            throw new IllegalStateException("Pose stack not empty");
        }
    }

    private static boolean isLocalVehicle(Entity entity, @Nullable Entity vehicle) {
        for (; vehicle != null; vehicle = vehicle.getVehicle()) {
            if (entity == vehicle) return true;
        }
        return false;
    }

    private void renderBlockEntitySections(Map<ChunkRenderDispatcher.RenderChunk, List<BlockEntity>> sections, Frustum frustum,
            PoseStack pose, MultiBufferSource buffers, float partialTick, double camX, double camY, double camZ) {
        for (var entry : sections.entrySet()) {
            if (entry.getKey().isVisible(frustum)) this.renderSectionBlockEntities(entry.getValue(), pose, buffers, partialTick, camX, camY, camZ);
        }
    }

    private void renderRetainedSignText(Frustum frustum, SectorVec3 camera, PoseStack pose, MultiBufferSource buffers,
            double camX, double camY, double camZ) {
        if (this.retainedSignText.isEmpty()) return;
        int x = (int) camera.blockX().lowLimb(), y = (int) Math.floor(camera.y()), z = (int) camera.blockZ().lowLimb();
        for (var entry : this.retainedSignText.entrySet()) {
            BlockPos origin = entry.getKey().getOrigin();
            int dx = (int) origin.xLow() - x, dy = origin.getY() - y, dz = (int) origin.zLow() - z;
            // GPU terrain already verified the exact local window. Reject sections
            // outside the text render radius before calling the wide-world frustum test.
            if (dx < -80 || dx > 64 || dy < -80 || dy > 64 || dz < -80 || dz > 64 || !entry.getKey().isVisible(frustum)) continue;
            for (SignBlockEntity sign : entry.getValue()) {
                pose.pushPose();
                this.translateBlockEntityToCamera(pose, sign.getBlockPos(), camX, camY, camZ);
                this.blockEntityRenderDispatcher.renderSignText(sign, pose, buffers);
                pose.popPose();
            }
        }
    }

    private void renderSectionBlockEntities(List<BlockEntity> blockEntities, PoseStack poseStack, MultiBufferSource bufferSource,
            float partialTick, double camX, double camY, double camZ) {
        for (int i = 0, count = blockEntities.size(); i < count; ++i) {
            BlockEntity blockEntity = blockEntities.get(i);
            if (blockEntity.isRemoved()) continue;
            BlockPos pos = blockEntity.getBlockPos();
            MultiBufferSource buffers = bufferSource;
            poseStack.pushPose();
            this.translateBlockEntityToCamera(poseStack, pos, camX, camY, camZ);
            SortedSet<BlockDestructionProgress> progress = this.destructionProgress.isEmpty() ? null : this.destructionProgress.get(pos);
            if (progress != null && !progress.isEmpty()) {
                int stage = progress.last().getProgress();
                if (stage >= 0) {
                    PoseStack.Pose pose = poseStack.last();
                    VertexConsumer decal = new SheetedDecalTextureGenerator(this.renderBuffers.crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(stage)), pose.pose(), pose.normal());
                    buffers = type -> {
                        VertexConsumer consumer = bufferSource.getBuffer(type);
                        return type.affectsCrumbling() ? VertexMultiConsumer.create(decal, consumer) : consumer;
                    };
                }
            }
            this.blockEntityRenderDispatcher.render(blockEntity, partialTick, poseStack, buffers);
            poseStack.popPose();
        }
    }

    /**
     * Rebases a block entity's integral world position before it reaches the float-backed pose stack. Unlike ordinary entities, block entities have an exact {@link BlockPos}; retaining those Int1088 X/Z components until this subtraction
     * keeps models aligned with their intact hitboxes.
     */
    private void translateBlockEntityToCamera(PoseStack p_109514_, BlockPos pSoundEvent, double pPos, double p_109517_, double pEntity) {
        if (this.exactRenderCamera != null) {
            p_109514_.translate(this.exactRenderCamera.relativeX(pSoundEvent.getX()), this.exactRenderCamera.relativeY(pSoundEvent.getY()), this.exactRenderCamera.relativeZ(pSoundEvent.getZ()));
        } else {
            CameraRelativePosition camera = CameraRelativePosition.of(SectorVec3.fromApproximate(pPos, p_109517_, pEntity));
            p_109514_.translate(camera.relativeX(pSoundEvent.getX()), camera.relativeY(pSoundEvent.getY()), camera.relativeZ(pSoundEvent.getZ()));
        }
    }

    private void renderEntity(Entity pEntity, double pCamX, double pCamY, double pCamZ, float pPartialTick, PoseStack pPoseStack, MultiBufferSource pBufferSource) {
        SectorVec3 current = pEntity.sectorPosition();
        SectorVec3 old = pEntity.oldExactPosition();
        if (old == null) old = current;
        SectorVec3 camera = Objects.requireNonNull(this.exactRenderCameraPosition, "exact render camera");
        double x = old.lerpRelativeX(current, pPartialTick, camera);
        double y = old.lerpRelativeY(current, pPartialTick, camera);
        double z = old.lerpRelativeZ(current, pPartialTick, camera);
        if (!(pPartialTick >= 0.0F && pPartialTick <= 1.0F) || old.localSpanExceeds(current)) {
            // Retain the saturating world-space behavior for teleports and
            // extrapolation; only ordinary local render motion bypasses it.
            SectorVec3 exact = old.lerpTo(current, pPartialTick);
            x = exact.relativeX(camera);
            y = exact.relativeY(camera);
            z = exact.relativeZ(camera);
        }
        float f = Mth.lerp(pPartialTick, pEntity.yRotO, pEntity.getYRot());
        this.entityRenderDispatcher.render(pEntity, x, y, z, f, pPartialTick, pPoseStack, pBufferSource, this.entityRenderDispatcher.getPackedLightCoords(pEntity, pPartialTick));
    }

    private void renderChunkLayer(RenderType pRenderType, PoseStack pPoseStack, double pCamX, double pCamY, double pCamZ, Matrix4f pProjectionMatrix) {
        RenderSystem.assertOnRenderThread();
        pRenderType.setupRenderState();
        if (pRenderType == RenderType.translucent()) {
            this.minecraft.getProfiler().push("translucent_sort");
            SectorVec3 camera = this.exactRenderCameraPosition != null ? this.exactRenderCameraPosition : SectorVec3.fromApproximate(pCamX, pCamY, pCamZ);
            if (this.transparentCameraOld == null || camera.distanceToSqr(this.transparentCameraOld) > 1.0D) {
                this.transparentCameraOld = camera;
                int j = 0;

                if (this.gpuTerrainFrame) {
                    this.resortGpuTerrainTransparency(pRenderType, camera);
                } else {
                    for (LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo : this.visibleRenderChunks) {
                        if (levelrenderer$renderchunkinfo.chunk.resortTransparency(pRenderType, this.chunkRenderDispatcher)
                                && ++j == TRANSPARENT_SORT_COUNT) break;
                    }
                }
            }

            this.minecraft.getProfiler().pop();
        }

        this.minecraft.getProfiler().push("filterempty");
        this.minecraft
                .getProfiler()
                .popPush(() -> {
                    return "render_" + pRenderType;
                });
        boolean flag = pRenderType != RenderType.translucent();
        ShaderInstance shaderinstance = RenderSystem.getShader();

        VertexBuffer.setupShaderSamplers(shaderinstance);

        if (shaderinstance.MODEL_VIEW_MATRIX != null) {
            shaderinstance.MODEL_VIEW_MATRIX.set(pPoseStack.last().pose());
        }

        if (shaderinstance.PROJECTION_MATRIX != null) {
            shaderinstance.PROJECTION_MATRIX.set(pProjectionMatrix);
        }

        if (shaderinstance.COLOR_MODULATOR != null) {
            shaderinstance.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        }

        if (shaderinstance.FOG_START != null) {
            shaderinstance.FOG_START.set(RenderSystem.getShaderFogStart());
        }

        if (shaderinstance.FOG_END != null) {
            shaderinstance.FOG_END.set(RenderSystem.getShaderFogEnd());
        }

        if (shaderinstance.FOG_COLOR != null) {
            shaderinstance.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        }

        if (shaderinstance.FOG_SHAPE != null) {
            shaderinstance.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        }

        if (shaderinstance.TEXTURE_MATRIX != null) {
            shaderinstance.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        }

        if (shaderinstance.GAME_TIME != null) {
            shaderinstance.GAME_TIME.set(RenderSystem.getShaderGameTime());
        }

        CameraRelativePosition camRel = this.chunkLayerCamera;
        RenderSystem.setupShaderLights(shaderinstance);
        shaderinstance.apply();
        Uniform uniform = shaderinstance.CHUNK_OFFSET;
        int renderLayerBit = ChunkRenderDispatcher.CompiledChunk.layerBit(pRenderType);

        ChunkBufferArena arena = this.chunkBufferArena;
        if (arena != null) {
            if (uniform != null) {
                uniform.set(Vector3f.ZERO);
                uniform.upload();
            }
            int layer = Integer.numberOfTrailingZeros(renderLayerBit);
            if (this.gpuTerrainFrame) this.gpuTerrain.drawLayer(layer, pRenderType.mode().asGLMode);
            else arena.drawLayer(layer, pRenderType.mode().asGLMode, shaderinstance);
        } else {
            for (int i = 0, count = this.visibleRenderChunks.size(); i < count; ++i) {
                ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk = this.visibleRenderChunks.get(flag ? i : count - 1 - i).chunk;
                ChunkRenderDispatcher.CompiledChunk compiledChunk = chunkrenderdispatcher$renderchunk.getCompiledChunk();
                if (compiledChunk.hasRenderLayer(renderLayerBit)) {
                    VertexBuffer vertexbuffer = chunkrenderdispatcher$renderchunk.getBuffer(pRenderType);
                    BlockPos blockpos = chunkrenderdispatcher$renderchunk.getOrigin();
                    if (uniform != null) {
                        uniform.set((float) camRel.relativeX(blockpos.getX()), (float) camRel.relativeY(blockpos.getY()), (float) camRel.relativeZ(blockpos.getZ()));
                        uniform.upload();
                    }

                    vertexbuffer.bind();
                    vertexbuffer.draw();
                }
            }
        }

        if (uniform != null) {
            uniform.set(Vector3f.ZERO);
        }

        shaderinstance.clear();
        VertexBuffer.unbind();
        this.minecraft.getProfiler().pop();
        pRenderType.clearRenderState();
    }

    private void resortGpuTerrainTransparency(RenderType type, SectorVec3 camera) {
        CameraRelativePosition relative = this.exactRenderCamera != null ? this.exactRenderCamera : CameraRelativePosition.of(camera);
        // Match the existing budget and prefer nearby sections over upload order.
        ChunkRenderDispatcher.RenderChunk[] candidates = this.translucentSortCandidates;
        double[] distances = this.translucentSortDistances;
        int count = 0;
        Frustum frustum = this.capturedFrustum != null ? this.capturedFrustum : this.cullingFrustum;
        for (ChunkRenderDispatcher.RenderChunk chunk : this.translucentSections) {
            BlockPos origin = chunk.getOrigin();
            double x = relative.relativeX(origin.getX()) + 8, y = relative.relativeY(origin.getY()) + 8, z = relative.relativeZ(origin.getZ()) + 8;
            double distance = x * x + y * y + z * z;
            int i = count;
            if ((i == TRANSPARENT_SORT_COUNT && distance >= distances[i - 1]) || !chunk.isVisible(frustum)) continue;
            if (i == TRANSPARENT_SORT_COUNT) --i;
            else ++count;
            while (i > 0 && distance < distances[i - 1]) {
                distances[i] = distances[i - 1];
                candidates[i] = candidates[i - 1];
                --i;
            }
            distances[i] = distance;
            candidates[i] = chunk;
        }
        try {
            for (int i = 0; i < count; ++i) candidates[i].resortTransparency(type, this.chunkRenderDispatcher);
        } finally {
            Arrays.fill(candidates, 0, count, null);
        }
    }

    private void prepareChunkLayerCommands(Camera camera, double cameraX, double cameraY, double cameraZ) {
        SectorVec3 exactCamera = camera.exactPosition();
        this.chunkLayerCamera = this.exactRenderCamera != null
                ? this.exactRenderCamera
                : CameraRelativePosition.of(exactCamera != null ? exactCamera : SectorVec3.fromApproximate(cameraX, cameraY, cameraZ));

        ChunkBufferArena arena = this.chunkBufferArena;
        if (arena == null) return;

        int layerCount = RenderType.chunkBufferLayers().size();
        int visibleCount = this.visibleRenderChunks.size();
        for (int layer = 0; layer < layerCount; ++layer) {
            arena.beginLayerCommands(layer, visibleCount);
        }

        CameraRelativePosition camRel = this.chunkLayerCamera;
        for (int index = 0; index < visibleCount; ++index) {
            LevelRenderer.RenderChunkInfo info = this.visibleRenderChunks.get(index);
            ChunkRenderDispatcher.RenderChunk chunk = info.chunk;
            ChunkRenderDispatcher.CompiledChunk compiledChunk = chunk.getCompiledChunk();
            int renderLayerMask = compiledChunk.getRenderLayerMask();
            if (renderLayerMask == 0) continue;

            BlockPos origin = chunk.getOrigin();
            float x = (float) camRel.relativeX(origin.getX());
            float y = (float) camRel.relativeY(origin.getY());
            float z = (float) camRel.relativeZ(origin.getZ());
            for (int layer = 0; layer < layerCount; ++layer) {
                if ((renderLayerMask & (1 << layer)) == 0) continue;
                ChunkBufferArena.Slice slice = chunk.getArenaSlice(layer);
                if (slice != null && slice.indexCount() != 0) {
                    arena.addLayerCommand(layer, slice, x, y, z, layer == 3);
                }
            }
        }

        for (int layer = 0; layer < layerCount; ++layer) {
            arena.finishLayerCommands(layer, layer == 3);
        }
    }

    private void renderDebug(Camera pCamera) {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferbuilder = tesselator.getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        if (this.minecraft.chunkPath || this.minecraft.chunkVisibility) {
            SectorVec3 exactCamera = pCamera.exactPosition();
            Vec3 cameraPosition = pCamera.getPosition();
            CameraRelativePosition debugCamera = CameraRelativePosition.of(exactCamera != null ? exactCamera : SectorVec3.fromApproximate(cameraPosition.x, cameraPosition.y, cameraPosition.z));
            RenderSystem.depthMask(true);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableTexture();

            for (LevelRenderer.RenderChunkInfo levelrenderer$renderchunkinfo : this.renderChunksInFrustum) {
                ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk = levelrenderer$renderchunkinfo.chunk;
                ChunkRenderDispatcher.CompiledChunk compiledChunk = chunkrenderdispatcher$renderchunk.getCompiledChunk();
                BlockPos blockpos = chunkrenderdispatcher$renderchunk.getOrigin();
                PoseStack posestack = RenderSystem.getModelViewStack();
                posestack.pushPose();
                posestack.translate(debugCamera.relativeX(blockpos.getX()), debugCamera.relativeY(blockpos.getY()), debugCamera.relativeZ(blockpos.getZ()));
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
                if (this.minecraft.chunkPath) {
                    bufferbuilder.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
                    RenderSystem.lineWidth(5.0F);
                    int i = levelrenderer$renderchunkinfo.step == 0 ? 0 : Mth.hsvToRgb((float) levelrenderer$renderchunkinfo.step / 50.0F, 0.9F, 0.9F);
                    int j = i >> 16 & 255;
                    int k = i >> 8 & 255;
                    int l = i & 255;

                    for (int i1 = 0; i1 < DIRECTIONS.length; ++i1) {
                        if (levelrenderer$renderchunkinfo.hasSourceDirection(i1)) {
                            Direction direction = DIRECTIONS[i1];
                            bufferbuilder.vertex(8.0D, 8.0D, 8.0D).color(j, k, l, 255).normal((float) direction.getStepX(), (float) direction.getStepY(), (float) direction.getStepZ()).endVertex();
                            bufferbuilder
                                    .vertex((double) (8 - 16 * direction.getStepX()), (double) (8 - 16 * direction.getStepY()), (double) (8 - 16 * direction.getStepZ()))
                                    .color(j, k, l, 255)
                                    .normal((float) direction.getStepX(), (float) direction.getStepY(), (float) direction.getStepZ())
                                    .endVertex();
                        }
                    }

                    tesselator.end();
                    RenderSystem.lineWidth(1.0F);
                }

                if (this.minecraft.chunkVisibility && !compiledChunk.hasNoRenderableLayers()) {
                    bufferbuilder.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
                    RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
                    RenderSystem.lineWidth(5.0F);
                    int j1 = 0;

                    for (Direction direction2 : DIRECTIONS) {
                        for (Direction direction1 : DIRECTIONS) {
                            boolean flag = compiledChunk.facesCanSeeEachother(direction2, direction1);
                            if (!flag) {
                                ++j1;
                                bufferbuilder
                                        .vertex((double) (8 + 8 * direction2.getStepX()), (double) (8 + 8 * direction2.getStepY()), (double) (8 + 8 * direction2.getStepZ()))
                                        .color(255, 0, 0, 255)
                                        .normal((float) direction2.getStepX(), (float) direction2.getStepY(), (float) direction2.getStepZ())
                                        .endVertex();
                                bufferbuilder
                                        .vertex((double) (8 + 8 * direction1.getStepX()), (double) (8 + 8 * direction1.getStepY()), (double) (8 + 8 * direction1.getStepZ()))
                                        .color(255, 0, 0, 255)
                                        .normal((float) direction1.getStepX(), (float) direction1.getStepY(), (float) direction1.getStepZ())
                                        .endVertex();
                            }
                        }
                    }

                    tesselator.end();
                    RenderSystem.lineWidth(1.0F);
                    RenderSystem.setShader(GameRenderer::getPositionColorShader);
                    if (j1 > 0) {
                        bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                        float f = 0.5F;
                        float f1 = 0.2F;
                        bufferbuilder.vertex(0.5D, 15.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 15.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 15.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 15.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 0.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 0.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 0.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 0.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 15.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 15.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 0.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 0.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 0.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 0.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 15.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 15.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 0.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 0.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 15.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 15.5D, 0.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 15.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 15.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(15.5D, 0.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        bufferbuilder.vertex(0.5D, 0.5D, 15.5D).color(0.9F, 0.9F, 0.0F, 0.2F).endVertex();
                        tesselator.end();
                    }
                }

                posestack.popPose();
                RenderSystem.applyModelViewMatrix();
            }

            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.enableTexture();
        }

        if (this.capturedFrustum != null) {
            RenderSystem.disableCull();
            RenderSystem.disableTexture();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.lineWidth(5.0F);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            PoseStack posestack1 = RenderSystem.getModelViewStack();
            posestack1.pushPose();
            SectorVec3 cameraPosition = pCamera.exactPosition();
            if (cameraPosition == null) {
                Vec3 approximate = pCamera.getPosition();
                cameraPosition = SectorVec3.fromApproximate(approximate.x, approximate.y, approximate.z);
            }
            Vec3 frustumOffset = this.exactFrustumPosition.relativeTo(cameraPosition);
            posestack1.translate(frustumOffset.x, frustumOffset.y, frustumOffset.z);
            RenderSystem.applyModelViewMatrix();
            RenderSystem.depthMask(true);
            bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            this.addFrustumQuad(bufferbuilder, 0, 1, 2, 3, 0, 1, 1);
            this.addFrustumQuad(bufferbuilder, 4, 5, 6, 7, 1, 0, 0);
            this.addFrustumQuad(bufferbuilder, 0, 1, 5, 4, 1, 1, 0);
            this.addFrustumQuad(bufferbuilder, 2, 3, 7, 6, 0, 0, 1);
            this.addFrustumQuad(bufferbuilder, 0, 4, 7, 3, 0, 1, 0);
            this.addFrustumQuad(bufferbuilder, 1, 5, 6, 2, 1, 0, 1);
            tesselator.end();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
            bufferbuilder.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            this.addFrustumVertex(bufferbuilder, 0);
            this.addFrustumVertex(bufferbuilder, 1);
            this.addFrustumVertex(bufferbuilder, 1);
            this.addFrustumVertex(bufferbuilder, 2);
            this.addFrustumVertex(bufferbuilder, 2);
            this.addFrustumVertex(bufferbuilder, 3);
            this.addFrustumVertex(bufferbuilder, 3);
            this.addFrustumVertex(bufferbuilder, 0);
            this.addFrustumVertex(bufferbuilder, 4);
            this.addFrustumVertex(bufferbuilder, 5);
            this.addFrustumVertex(bufferbuilder, 5);
            this.addFrustumVertex(bufferbuilder, 6);
            this.addFrustumVertex(bufferbuilder, 6);
            this.addFrustumVertex(bufferbuilder, 7);
            this.addFrustumVertex(bufferbuilder, 7);
            this.addFrustumVertex(bufferbuilder, 4);
            this.addFrustumVertex(bufferbuilder, 0);
            this.addFrustumVertex(bufferbuilder, 4);
            this.addFrustumVertex(bufferbuilder, 1);
            this.addFrustumVertex(bufferbuilder, 5);
            this.addFrustumVertex(bufferbuilder, 2);
            this.addFrustumVertex(bufferbuilder, 6);
            this.addFrustumVertex(bufferbuilder, 3);
            this.addFrustumVertex(bufferbuilder, 7);
            tesselator.end();
            posestack1.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.enableTexture();
            RenderSystem.lineWidth(1.0F);
        }
    }

    private void addFrustumVertex(VertexConsumer pConsumer, int pVertex) {
        pConsumer.vertex((double) this.frustumPoints[pVertex].x(), (double) this.frustumPoints[pVertex].y(), (double) this.frustumPoints[pVertex].z()).color(0, 0, 0, 255).normal(0.0F, 0.0F, -1.0F).endVertex();
    }

    private void addFrustumQuad(VertexConsumer pConsumer, int pVertex1, int pVertex2, int pVertex3, int pVertex4, int pRed, int pGreen, int pBlue) {
        float f = 0.25F;
        pConsumer.vertex((double) this.frustumPoints[pVertex1].x(), (double) this.frustumPoints[pVertex1].y(), (double) this.frustumPoints[pVertex1].z()).color((float) pRed, (float) pGreen, (float) pBlue, 0.25F).endVertex();
        pConsumer.vertex((double) this.frustumPoints[pVertex2].x(), (double) this.frustumPoints[pVertex2].y(), (double) this.frustumPoints[pVertex2].z()).color((float) pRed, (float) pGreen, (float) pBlue, 0.25F).endVertex();
        pConsumer.vertex((double) this.frustumPoints[pVertex3].x(), (double) this.frustumPoints[pVertex3].y(), (double) this.frustumPoints[pVertex3].z()).color((float) pRed, (float) pGreen, (float) pBlue, 0.25F).endVertex();
        pConsumer.vertex((double) this.frustumPoints[pVertex4].x(), (double) this.frustumPoints[pVertex4].y(), (double) this.frustumPoints[pVertex4].z()).color((float) pRed, (float) pGreen, (float) pBlue, 0.25F).endVertex();
    }

    public void captureFrustum() {
        this.captureFrustum = true;
    }

    public void killFrustum() {
        this.capturedFrustum = null;
    }

    public void tick() {
        ++this.ticks;
        if (this.ticks % 20 == 0) {
            Iterator<BlockDestructionProgress> iterator = this.destroyingBlocks.values().iterator();

            while (iterator.hasNext()) {
                BlockDestructionProgress blockdestructionprogress = iterator.next();
                int i = blockdestructionprogress.getUpdatedRenderTick();
                if (this.ticks - i > 400) {
                    iterator.remove();
                    this.removeProgress(blockdestructionprogress);
                }
            }
        }
    }

    private void removeProgress(BlockDestructionProgress pProgress) {
        Set<BlockDestructionProgress> set = this.destructionProgress.get(pProgress.getPos());
        set.remove(pProgress);
        if (set.isEmpty()) {
            this.destructionProgress.remove(pProgress.getPos());
            this.refreshBlockEntityModel(pProgress.getPos());
        }
    }

    private void renderEndSky(PoseStack pPoseStack) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, END_SKY_LOCATION);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferbuilder = tesselator.getBuilder();

        for (int i = 0; i < 6; ++i) {
            pPoseStack.pushPose();
            if (i == 1) {
                pPoseStack.mulPoseDegrees(Vector3f.XP, 90.0F);
            }

            if (i == 2) {
                pPoseStack.mulPoseDegrees(Vector3f.XP, -90.0F);
            }

            if (i == 3) {
                pPoseStack.mulPoseDegrees(Vector3f.XP, 180.0F);
            }

            if (i == 4) {
                pPoseStack.mulPoseDegrees(Vector3f.ZP, 90.0F);
            }

            if (i == 5) {
                pPoseStack.mulPoseDegrees(Vector3f.ZP, -90.0F);
            }

            Matrix4f matrix4f = pPoseStack.last().pose();
            bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            bufferbuilder.vertex(matrix4f, -100.0F, -100.0F, -100.0F).uv(0.0F, 0.0F).color(40, 40, 40, 255).endVertex();
            bufferbuilder.vertex(matrix4f, -100.0F, -100.0F, 100.0F).uv(0.0F, 16.0F).color(40, 40, 40, 255).endVertex();
            bufferbuilder.vertex(matrix4f, 100.0F, -100.0F, 100.0F).uv(16.0F, 16.0F).color(40, 40, 40, 255).endVertex();
            bufferbuilder.vertex(matrix4f, 100.0F, -100.0F, -100.0F).uv(16.0F, 0.0F).color(40, 40, 40, 255).endVertex();
            tesselator.end();
            pPoseStack.popPose();
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableTexture();
        RenderSystem.disableBlend();
    }

    public void renderSky(PoseStack p_202424_, Matrix4f p_202425_, float p_202426_, Camera p_202427_, boolean p_202428_, Runnable p_202429_) {
        p_202429_.run();
        if (!p_202428_) {
            FogType fogtype = p_202427_.getFluidInCamera();
            if (fogtype != FogType.POWDER_SNOW && fogtype != FogType.LAVA && !this.doesMobEffectBlockSky(p_202427_)) {
                if (this.level.effects().skyType() == DimensionSpecialEffects.SkyType.END) {
                    this.renderEndSky(p_202424_);
                    RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                    VertexBuffer.unbind();
                } else if (this.level.effects().skyType() == DimensionSpecialEffects.SkyType.NORMAL) {
                    RenderSystem.disableTexture();
                    Vec3 vec3 = this.level.getSkyColor(p_202427_.exactPosition(), p_202426_);
                    float f = (float) vec3.x;
                    float f1 = (float) vec3.y;
                    float f2 = (float) vec3.z;
                    FogRenderer.levelFogColor();
                    BufferBuilder bufferbuilder = Tesselator.getInstance().getBuilder();
                    RenderSystem.depthMask(false);
                    RenderSystem.setShaderColor(f, f1, f2, 1.0F);
                    RenderSystem.setShader(GameRenderer::getPositionShader);
                    ShaderInstance shaderinstance = RenderSystem.getShader();
                    this.skyBuffer.bind();
                    this.skyBuffer.drawWithShader(p_202424_.last().pose(), p_202425_, shaderinstance);
                    VertexBuffer.unbind();
                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    float[] afloat = this.level.effects().getSunriseColor(this.level.getTimeOfDay(p_202426_), p_202426_);
                    if (afloat != null) {
                        RenderSystem.setShader(GameRenderer::getPositionColorShader);
                        RenderSystem.disableTexture();
                        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                        p_202424_.pushPose();
                        p_202424_.mulPoseDegrees(Vector3f.XP, 90.0F);
                        float f3 = Mth.sin(this.level.getSunAngle(p_202426_)) < 0.0F ? 180.0F : 0.0F;
                        p_202424_.mulPoseDegrees(Vector3f.ZP, f3);
                        p_202424_.mulPoseDegrees(Vector3f.ZP, 90.0F);
                        float f4 = afloat[0];
                        float f5 = afloat[1];
                        float f6 = afloat[2];
                        Matrix4f matrix4f = p_202424_.last().pose();
                        bufferbuilder.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
                        bufferbuilder.vertex(matrix4f, 0.0F, 100.0F, 0.0F).color(f4, f5, f6, afloat[3]).endVertex();

                        for (int i = 0; i <= 16; ++i) {
                            float f7 = (float) i * ((float) Math.PI * 2F) / 16.0F;
                            float f8 = Mth.sin(f7);
                            float f9 = Mth.cos(f7);
                            bufferbuilder.vertex(matrix4f, f8 * 120.0F, f9 * 120.0F, -f9 * 40.0F * afloat[3]).color(afloat[0], afloat[1], afloat[2], 0.0F).endVertex();
                        }

                        BufferUploader.drawWithShader(bufferbuilder.end());
                        p_202424_.popPose();
                    }

                    RenderSystem.enableTexture();
                    RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
                    p_202424_.pushPose();
                    float f11 = 1.0F - this.level.getRainLevel(p_202426_);
                    RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, f11);
                    p_202424_.mulPoseDegrees(Vector3f.YP, -90.0F);
                    p_202424_.mulPoseDegrees(Vector3f.XP, this.level.getTimeOfDay(p_202426_) * 360.0F);
                    Matrix4f matrix4f1 = p_202424_.last().pose();
                    float f12 = 30.0F;
                    RenderSystem.setShader(GameRenderer::getPositionTexShader);
                    RenderSystem.setShaderTexture(0, SUN_LOCATION);
                    bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                    bufferbuilder.vertex(matrix4f1, -f12, 100.0F, -f12).uv(0.0F, 0.0F).endVertex();
                    bufferbuilder.vertex(matrix4f1, f12, 100.0F, -f12).uv(1.0F, 0.0F).endVertex();
                    bufferbuilder.vertex(matrix4f1, f12, 100.0F, f12).uv(1.0F, 1.0F).endVertex();
                    bufferbuilder.vertex(matrix4f1, -f12, 100.0F, f12).uv(0.0F, 1.0F).endVertex();
                    BufferUploader.drawWithShader(bufferbuilder.end());
                    f12 = 20.0F;
                    RenderSystem.setShaderTexture(0, MOON_LOCATION);
                    int j = this.level.getMoonPhase();
                    int k = j % 4;
                    int l = j / 4 % 2;
                    float f13 = (float) k / 4.0F;
                    float f14 = (float) l / 2.0F;
                    float f15 = (float) (k + 1) / 4.0F;
                    float f16 = (float) (l + 1) / 2.0F;
                    bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                    bufferbuilder.vertex(matrix4f1, -f12, -100.0F, f12).uv(f15, f16).endVertex();
                    bufferbuilder.vertex(matrix4f1, f12, -100.0F, f12).uv(f13, f16).endVertex();
                    bufferbuilder.vertex(matrix4f1, f12, -100.0F, -f12).uv(f13, f14).endVertex();
                    bufferbuilder.vertex(matrix4f1, -f12, -100.0F, -f12).uv(f15, f14).endVertex();
                    BufferUploader.drawWithShader(bufferbuilder.end());
                    RenderSystem.disableTexture();
                    float f10 = this.level.getStarBrightness(p_202426_) * f11;
                    if (f10 > 0.0F) {
                        RenderSystem.setShaderColor(f10, f10, f10, f10);
                        FogRenderer.setupNoFog();
                        this.starBuffer.bind();
                        this.starBuffer.drawWithShader(p_202424_.last().pose(), p_202425_, GameRenderer.getPositionShader());
                        VertexBuffer.unbind();
                        p_202429_.run();
                    }

                    RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                    RenderSystem.defaultBlendFunc();
                    RenderSystem.disableBlend();
                    p_202424_.popPose();
                    RenderSystem.disableTexture();
                    RenderSystem.setShaderColor(0.0F, 0.0F, 0.0F, 1.0F);
                    double d0 = p_202427_.getPosition().y - this.level.getLevelData().getHorizonHeight(this.level);
                    if (d0 < 0.0D) {
                        p_202424_.pushPose();
                        p_202424_.translate(0.0D, 12.0D, 0.0D);
                        this.darkBuffer.bind();
                        this.darkBuffer.drawWithShader(p_202424_.last().pose(), p_202425_, shaderinstance);
                        VertexBuffer.unbind();
                        p_202424_.popPose();
                    }

                    RenderSystem.enableTexture();
                    RenderSystem.depthMask(true);
                    RenderSystem.disableBlend();
                    RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                    VertexBuffer.unbind();
                }
            }
        }
    }

    private boolean doesMobEffectBlockSky(Camera p_234311_) {
        Entity entity = p_234311_.getEntity();
        if (!(entity instanceof LivingEntity livingentity)) {
            return false;
        } else {
            return livingentity.hasEffect(MobEffects.BLINDNESS) || livingentity.hasEffect(MobEffects.DARKNESS);
        }
    }

    public void renderClouds(PoseStack pPoseStack, Matrix4f pProjectionMatrix, float pPartialTick, double pCamX, double pCamY, double pCamZ) {
        float f = this.level.effects().getCloudHeight();
        if (!Float.isNaN(f)) {
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.depthMask(true);
            float f1 = 12.0F;
            float f2 = 4.0F;
            double d0 = 2.0E-4D;
            double d1 = (double) (((float) this.ticks + pPartialTick) * 0.03F);
            Camera camera = this.minecraft.gameRenderer.getMainCamera();
            SectorVec3 exactCamera = camera.exactPosition();
            double d2;
            double d3;
            double d4;
            if (exactCamera != null) {
                // Keep cloud coordinates local to the camera. Only the bounded periodic phase is retained, so the large world coordinate never reaches the floating-point render transform.
                double cloudX = (double) ViewArea.floorMod(exactCamera.blockX(), 24576) + exactCamera.subX();
                double cloudZ = (double) ViewArea.floorMod(exactCamera.blockZ(), 24576) + exactCamera.subZ();
                d2 = getCloudPhase(cloudX, d1, 0.0D);
                d3 = (double) f - exactCamera.y() + 0.33D;
                d4 = getCloudPhase(cloudZ, 0.0D, 0.33D);
            } else {
                d2 = getCloudPhase(pCamX, d1, 0.0D);
                d3 = (double) (f - (float) pCamY + 0.33F);
                d4 = getCloudPhase(pCamZ, 0.0D, 0.33D);
            }
            float f3 = (float) (d2 - (double) Mth.floor(d2));
            float f4 = (float) (d3 / 4.0D - (double) Mth.floor(d3 / 4.0D)) * 4.0F;
            float f5 = (float) (d4 - (double) Mth.floor(d4));
            Vec3 vec3 = this.level.getCloudColor(pPartialTick);
            int i = (int) Math.floor(d2);
            int j = (int) Math.floor(d3 / 4.0D);
            int k = (int) Math.floor(d4);
            if (i != this.prevCloudX || j != this.prevCloudY || k != this.prevCloudZ || this.minecraft.options.getCloudsType() != this.prevCloudsType || this.prevCloudColor.distanceToSqr(vec3) > 2.0E-4D) {
                this.prevCloudX = i;
                this.prevCloudY = j;
                this.prevCloudZ = k;
                this.prevCloudColor = vec3;
                this.prevCloudsType = this.minecraft.options.getCloudsType();
                this.generateClouds = true;
            }

            if (this.generateClouds) {
                this.generateClouds = false;
                BufferBuilder bufferbuilder = Tesselator.getInstance().getBuilder();
                if (this.cloudBuffer != null) {
                    this.cloudBuffer.close();
                }

                this.cloudBuffer = new VertexBuffer();
                BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = this.buildClouds(bufferbuilder, d2, d3, d4, vec3);
                this.cloudBuffer.bind();
                this.cloudBuffer.upload(bufferbuilder$renderedbuffer);
                VertexBuffer.unbind();
            }

            RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
            RenderSystem.setShaderTexture(0, CLOUDS_LOCATION);
            FogRenderer.levelFogColor();
            pPoseStack.pushPose();
            pPoseStack.scale(12.0F, 1.0F, 12.0F);
            pPoseStack.translate((double) (-f3), (double) f4, (double) (-f5));
            if (this.cloudBuffer != null) {
                this.cloudBuffer.bind();
                int l = this.prevCloudsType == CloudStatus.FANCY ? 0 : 1;

                for (int i1 = l; i1 < 2; ++i1) {
                    if (i1 == 0) {
                        RenderSystem.colorMask(false, false, false, false);
                    } else {
                        RenderSystem.colorMask(true, true, true, true);
                    }

                    ShaderInstance shaderinstance = RenderSystem.getShader();
                    this.cloudBuffer.drawWithShader(pPoseStack.last().pose(), pProjectionMatrix, shaderinstance);
                }

                VertexBuffer.unbind();
            }

            pPoseStack.popPose();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static double getCloudPhase(double p_234313_, double p_234314_, double p_234315_) {
        long i = Mth.lfloor(p_234313_);
        double d0 = p_234313_ - (double) i;
        double d1 = ((double) Math.floorMod(i, 24576L) + d0 + p_234314_) / 12.0D + p_234315_;
        return Mth.positiveModulo(d1, 2048.0D);
    }

    private BufferBuilder.RenderedBuffer buildClouds(BufferBuilder pBuilder, double pX, double pY, double pZ, Vec3 pCloudColor) {
        float f = 4.0F;
        float f1 = 0.00390625F;
        int i = 8;
        int j = 4;
        float f2 = 9.765625E-4F;
        float f3 = (float) Mth.floor(pX) * 0.00390625F;
        float f4 = (float) Mth.floor(pZ) * 0.00390625F;
        float f5 = (float) pCloudColor.x;
        float f6 = (float) pCloudColor.y;
        float f7 = (float) pCloudColor.z;
        float f8 = f5 * 0.9F;
        float f9 = f6 * 0.9F;
        float f10 = f7 * 0.9F;
        float f11 = f5 * 0.7F;
        float f12 = f6 * 0.7F;
        float f13 = f7 * 0.7F;
        float f14 = f5 * 0.8F;
        float f15 = f6 * 0.8F;
        float f16 = f7 * 0.8F;
        RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
        pBuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        float f17 = (float) Math.floor(pY / 4.0D) * 4.0F;
        if (this.prevCloudsType == CloudStatus.FANCY) {
            for (int k = -3; k <= 4; ++k) {
                for (int l = -3; l <= 4; ++l) {
                    float f18 = (float) (k * 8);
                    float f19 = (float) (l * 8);
                    if (f17 > -5.0F) {
                        pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 0.0F), (double) (f19 + 8.0F))
                                .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                .color(f11, f12, f13, 0.8F)
                                .normal(0.0F, -1.0F, 0.0F)
                                .endVertex();
                        pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 0.0F), (double) (f19 + 8.0F))
                                .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                .color(f11, f12, f13, 0.8F)
                                .normal(0.0F, -1.0F, 0.0F)
                                .endVertex();
                        pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 0.0F), (double) (f19 + 0.0F))
                                .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                .color(f11, f12, f13, 0.8F)
                                .normal(0.0F, -1.0F, 0.0F)
                                .endVertex();
                        pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 0.0F), (double) (f19 + 0.0F))
                                .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                .color(f11, f12, f13, 0.8F)
                                .normal(0.0F, -1.0F, 0.0F)
                                .endVertex();
                    }

                    if (f17 <= 5.0F) {
                        pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 4.0F - 9.765625E-4F), (double) (f19 + 8.0F))
                                .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                .color(f5, f6, f7, 0.8F)
                                .normal(0.0F, 1.0F, 0.0F)
                                .endVertex();
                        pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 4.0F - 9.765625E-4F), (double) (f19 + 8.0F))
                                .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                .color(f5, f6, f7, 0.8F)
                                .normal(0.0F, 1.0F, 0.0F)
                                .endVertex();
                        pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 4.0F - 9.765625E-4F), (double) (f19 + 0.0F))
                                .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                .color(f5, f6, f7, 0.8F)
                                .normal(0.0F, 1.0F, 0.0F)
                                .endVertex();
                        pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 4.0F - 9.765625E-4F), (double) (f19 + 0.0F))
                                .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                .color(f5, f6, f7, 0.8F)
                                .normal(0.0F, 1.0F, 0.0F)
                                .endVertex();
                    }

                    if (k > -1) {
                        for (int i1 = 0; i1 < 8; ++i1) {
                            pBuilder.vertex((double) (f18 + (float) i1 + 0.0F), (double) (f17 + 0.0F), (double) (f19 + 8.0F))
                                    .uv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(-1.0F, 0.0F, 0.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + (float) i1 + 0.0F), (double) (f17 + 4.0F), (double) (f19 + 8.0F))
                                    .uv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(-1.0F, 0.0F, 0.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + (float) i1 + 0.0F), (double) (f17 + 4.0F), (double) (f19 + 0.0F))
                                    .uv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(-1.0F, 0.0F, 0.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + (float) i1 + 0.0F), (double) (f17 + 0.0F), (double) (f19 + 0.0F))
                                    .uv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(-1.0F, 0.0F, 0.0F)
                                    .endVertex();
                        }
                    }

                    if (k <= 1) {
                        for (int j2 = 0; j2 < 8; ++j2) {
                            pBuilder.vertex((double) (f18 + (float) j2 + 1.0F - 9.765625E-4F), (double) (f17 + 0.0F), (double) (f19 + 8.0F))
                                    .uv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(1.0F, 0.0F, 0.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + (float) j2 + 1.0F - 9.765625E-4F), (double) (f17 + 4.0F), (double) (f19 + 8.0F))
                                    .uv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(1.0F, 0.0F, 0.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + (float) j2 + 1.0F - 9.765625E-4F), (double) (f17 + 4.0F), (double) (f19 + 0.0F))
                                    .uv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(1.0F, 0.0F, 0.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + (float) j2 + 1.0F - 9.765625E-4F), (double) (f17 + 0.0F), (double) (f19 + 0.0F))
                                    .uv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .color(f8, f9, f10, 0.8F)
                                    .normal(1.0F, 0.0F, 0.0F)
                                    .endVertex();
                        }
                    }

                    if (l > -1) {
                        for (int k2 = 0; k2 < 8; ++k2) {
                            pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 4.0F), (double) (f19 + (float) k2 + 0.0F))
                                    .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, -1.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 4.0F), (double) (f19 + (float) k2 + 0.0F))
                                    .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, -1.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 0.0F), (double) (f19 + (float) k2 + 0.0F))
                                    .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, -1.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 0.0F), (double) (f19 + (float) k2 + 0.0F))
                                    .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, -1.0F)
                                    .endVertex();
                        }
                    }

                    if (l <= 1) {
                        for (int l2 = 0; l2 < 8; ++l2) {
                            pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 4.0F), (double) (f19 + (float) l2 + 1.0F - 9.765625E-4F))
                                    .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, 1.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 4.0F), (double) (f19 + (float) l2 + 1.0F - 9.765625E-4F))
                                    .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, 1.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + 8.0F), (double) (f17 + 0.0F), (double) (f19 + (float) l2 + 1.0F - 9.765625E-4F))
                                    .uv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, 1.0F)
                                    .endVertex();
                            pBuilder.vertex((double) (f18 + 0.0F), (double) (f17 + 0.0F), (double) (f19 + (float) l2 + 1.0F - 9.765625E-4F))
                                    .uv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .color(f14, f15, f16, 0.8F)
                                    .normal(0.0F, 0.0F, 1.0F)
                                    .endVertex();
                        }
                    }
                }
            }
        } else {
            int j1 = 1;
            int k1 = 32;

            for (int l1 = -32; l1 < 32; l1 += 32) {
                for (int i2 = -32; i2 < 32; i2 += 32) {
                    pBuilder.vertex((double) (l1 + 0), (double) f17, (double) (i2 + 32)).uv((float) (l1 + 0) * 0.00390625F + f3, (float) (i2 + 32) * 0.00390625F + f4).color(f5, f6, f7, 0.8F).normal(0.0F, -1.0F, 0.0F).endVertex();
                    pBuilder.vertex((double) (l1 + 32), (double) f17, (double) (i2 + 32)).uv((float) (l1 + 32) * 0.00390625F + f3, (float) (i2 + 32) * 0.00390625F + f4).color(f5, f6, f7, 0.8F).normal(0.0F, -1.0F, 0.0F).endVertex();
                    pBuilder.vertex((double) (l1 + 32), (double) f17, (double) (i2 + 0)).uv((float) (l1 + 32) * 0.00390625F + f3, (float) (i2 + 0) * 0.00390625F + f4).color(f5, f6, f7, 0.8F).normal(0.0F, -1.0F, 0.0F).endVertex();
                    pBuilder.vertex((double) (l1 + 0), (double) f17, (double) (i2 + 0)).uv((float) (l1 + 0) * 0.00390625F + f3, (float) (i2 + 0) * 0.00390625F + f4).color(f5, f6, f7, 0.8F).normal(0.0F, -1.0F, 0.0F).endVertex();
                }
            }
        }

        return pBuilder.end();
    }

    private void compileChunks(Camera p_194371_, Frustum frustum) {
        this.minecraft.getProfiler().push("populate_chunks_to_compile");
        BlockPos cameraPos = p_194371_.getBlockPosition();
        try {
            if (this.gpuTerrainFrame) {
                for (ChunkRenderDispatcher.RenderChunk chunk : this.dirtyTerrainUpdates) {
                    if (this.dirtyTerrainUpdates.remove(chunk) && this.isCurrentTerrainSection(chunk)) this.trackDirtyTerrainSection(chunk);
                }
                Iterator<DirtyTerrainTile> tiles = this.dirtyTerrainTiles.values().iterator();
                while (tiles.hasNext()) {
                    DirtyTerrainTile tile = tiles.next();
                    if (!frustum.isVisible(tile.bounds)) continue;
                    Iterator<ChunkRenderDispatcher.RenderChunk> sections = tile.sections.iterator();
                    while (sections.hasNext()) {
                        ChunkRenderDispatcher.RenderChunk chunk = sections.next();
                        if (!chunk.isDirty() || !tile.contains(chunk.getOrigin())) {
                            sections.remove();
                            this.dirtyTerrainMembership.remove(chunk);
                        } else if (chunk.isVisible(frustum) && this.isLightReady(chunk) && chunk.hasAllNeighbors()) {
                            sections.remove();
                            this.dirtyTerrainMembership.remove(chunk);
                            this.queueChunkBuild(chunk, cameraPos);
                        }
                    }
                    if (tile.sections.isEmpty()) tiles.remove();
                }
            } else {
                for (int i = 0, count = this.renderChunksInFrustum.size(); i < count; ++i) {
                    ChunkRenderDispatcher.RenderChunk chunk = this.renderChunksInFrustum.get(i).chunk;
                    if (chunk.isDirty() && this.isLightReady(chunk)) this.queueChunkBuild(chunk, cameraPos);
                }
            }

            this.minecraft.getProfiler().popPush("upload");
            this.chunkRenderDispatcher.uploadAllPendingUploads();
            this.minecraft.getProfiler().popPush("schedule_async_compile");
            for (int i = 0, count = this.deferredChunkBuilds.size(); i < count; ++i) {
                this.deferredChunkBuilds.get(i).rebuildChunkAsync(this.chunkRenderDispatcher, this.renderRegionCache);
            }
        } finally {
            // Workers receive RenderChunkRegion snapshots, not the scheduling cache.
            this.deferredChunkBuilds.clear();
            this.renderRegionCache.clear();
        }

        this.minecraft.getProfiler().pop();
    }

    private boolean isLightReady(ChunkRenderDispatcher.RenderChunk chunk) {
        return this.level.getChunkAt(chunk.getOrigin()).isClientLightReady();
    }

    private void queueChunkBuild(ChunkRenderDispatcher.RenderChunk chunk, BlockPos cameraPos) {
        PrioritizeChunkUpdates prioritize = this.minecraft.options.prioritizeChunkUpdates().get();
        boolean synchronous = prioritize == PrioritizeChunkUpdates.NEARBY
                ? chunk.isDirtyFromPlayer() || sectionCenterDistanceSqr(chunk.getOrigin(), cameraPos) < 768.0D
                : prioritize == PrioritizeChunkUpdates.PLAYER_AFFECTED && chunk.isDirtyFromPlayer();
        if (synchronous) {
            this.minecraft.getProfiler().push("build_near_sync");
            this.chunkRenderDispatcher.rebuildChunkSync(chunk, this.renderRegionCache);
            this.minecraft.getProfiler().pop();
        } else {
            this.deferredChunkBuilds.add(chunk);
        }
    }

    static double sectionCenterDistanceSqr(BlockPos origin, BlockPos camera) {
        double x = relativeSectionCorner(origin.getX(), camera.getX(), 8);
        double y = (double) WorldBounds.addSaturated(origin.getY(), 8) - camera.getY();
        double z = relativeSectionCorner(origin.getZ(), camera.getZ(), 8);
        return x * x + y * y + z * z;
    }

    private void renderWorldBorder(Camera pCamera) {
        // Disabled borders have no geometry; never consult approximate camera X/Z.
        if (Double.isInfinite(this.level.getWorldBorder().getDistanceToBorder(pCamera.exactPosition()))) return;
        BufferBuilder bufferbuilder = Tesselator.getInstance().getBuilder();
        WorldBorder worldborder = this.level.getWorldBorder();
        double d0 = (double) (this.minecraft.options.getEffectiveRenderDistance() * 16);
        Vec3 center = worldborder.getExactCenter().relativeTo(pCamera.exactPosition());
        double minX = center.x - worldborder.getSize() / 2.0D;
        double maxX = center.x + worldborder.getSize() / 2.0D;
        double minZ = center.z - worldborder.getSize() / 2.0D;
        double maxZ = center.z + worldborder.getSize() / 2.0D;
        if (maxX <= d0 || minX >= -d0 || maxZ <= d0 || minZ >= -d0) {
            double d1 = 1.0D - worldborder.getDistanceToBorder(pCamera.exactPosition()) / d0;
            d1 = Math.pow(d1, 4.0D);
            d1 = Mth.clamp(d1, 0.0D, 1.0D);
            double d2 = 0.0D;
            double d3 = 0.0D;
            double d4 = (double) this.minecraft.gameRenderer.getDepthFar();
            RenderSystem.enableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
            RenderSystem.setShaderTexture(0, FORCEFIELD_LOCATION);
            RenderSystem.depthMask(Minecraft.useShaderTransparency());
            PoseStack posestack = RenderSystem.getModelViewStack();
            posestack.pushPose();
            RenderSystem.applyModelViewMatrix();
            int i = worldborder.getStatus().getColor();
            float f = (float) (i >> 16 & 255) / 255.0F;
            float f1 = (float) (i >> 8 & 255) / 255.0F;
            float f2 = (float) (i & 255) / 255.0F;
            RenderSystem.setShaderColor(f, f1, f2, (float) d1);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.polygonOffset(-3.0F, -3.0F);
            RenderSystem.enablePolygonOffset();
            RenderSystem.disableCull();
            float f3 = (float) (Util.getMillis() % 3000L) / 3000.0F;
            float f4 = 0.0F;
            float f5 = 0.0F;
            float f6 = (float) (d4 - Mth.frac(pCamera.getPosition().y));
            bufferbuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            double d5 = Math.max(Math.floor(-d0 + pCamera.exactPosition().subZ()) - pCamera.exactPosition().subZ(), minZ);
            double d6 = Math.min(Math.ceil(d0 + pCamera.exactPosition().subZ()) - pCamera.exactPosition().subZ(), maxZ);
            if (d2 > maxX - d0) {
                float f7 = 0.0F;

                for (double d7 = d5; d7 < d6; f7 += 0.5F) {
                    double d8 = Math.min(1.0D, d6 - d7);
                    float f8 = (float) d8 * 0.5F;
                    bufferbuilder.vertex(maxX, -d4, d7 - d3).uv(f3 - f7, f3 + f6).endVertex();
                    bufferbuilder.vertex(maxX, -d4, d7 + d8 - d3).uv(f3 - (f8 + f7), f3 + f6).endVertex();
                    bufferbuilder.vertex(maxX, d4, d7 + d8 - d3).uv(f3 - (f8 + f7), f3 + 0.0F).endVertex();
                    bufferbuilder.vertex(maxX, d4, d7 - d3).uv(f3 - f7, f3 + 0.0F).endVertex();
                    ++d7;
                }
            }

            if (d2 < minX + d0) {
                float f9 = 0.0F;

                for (double d9 = d5; d9 < d6; f9 += 0.5F) {
                    double d12 = Math.min(1.0D, d6 - d9);
                    float f12 = (float) d12 * 0.5F;
                    bufferbuilder.vertex(minX, -d4, d9 - d3).uv(f3 + f9, f3 + f6).endVertex();
                    bufferbuilder.vertex(minX, -d4, d9 + d12 - d3).uv(f3 + f12 + f9, f3 + f6).endVertex();
                    bufferbuilder.vertex(minX, d4, d9 + d12 - d3).uv(f3 + f12 + f9, f3 + 0.0F).endVertex();
                    bufferbuilder.vertex(minX, d4, d9 - d3).uv(f3 + f9, f3 + 0.0F).endVertex();
                    ++d9;
                }
            }

            d5 = Math.max(Math.floor(-d0 + pCamera.exactPosition().subX()) - pCamera.exactPosition().subX(), minX);
            d6 = Math.min(Math.ceil(d0 + pCamera.exactPosition().subX()) - pCamera.exactPosition().subX(), maxX);
            if (d3 > maxZ - d0) {
                float f10 = 0.0F;

                for (double d10 = d5; d10 < d6; f10 += 0.5F) {
                    double d13 = Math.min(1.0D, d6 - d10);
                    float f13 = (float) d13 * 0.5F;
                    bufferbuilder.vertex(d10 - d2, -d4, maxZ).uv(f3 + f10, f3 + f6).endVertex();
                    bufferbuilder.vertex(d10 + d13 - d2, -d4, maxZ).uv(f3 + f13 + f10, f3 + f6).endVertex();
                    bufferbuilder.vertex(d10 + d13 - d2, d4, maxZ).uv(f3 + f13 + f10, f3 + 0.0F).endVertex();
                    bufferbuilder.vertex(d10 - d2, d4, maxZ).uv(f3 + f10, f3 + 0.0F).endVertex();
                    ++d10;
                }
            }

            if (d3 < minZ + d0) {
                float f11 = 0.0F;

                for (double d11 = d5; d11 < d6; f11 += 0.5F) {
                    double d14 = Math.min(1.0D, d6 - d11);
                    float f14 = (float) d14 * 0.5F;
                    bufferbuilder.vertex(d11 - d2, -d4, minZ).uv(f3 - f11, f3 + f6).endVertex();
                    bufferbuilder.vertex(d11 + d14 - d2, -d4, minZ).uv(f3 - (f14 + f11), f3 + f6).endVertex();
                    bufferbuilder.vertex(d11 + d14 - d2, d4, minZ).uv(f3 - (f14 + f11), f3 + 0.0F).endVertex();
                    bufferbuilder.vertex(d11 - d2, d4, minZ).uv(f3 - f11, f3 + 0.0F).endVertex();
                    ++d11;
                }
            }

            BufferUploader.drawWithShader(bufferbuilder.end());
            RenderSystem.enableCull();
            RenderSystem.polygonOffset(0.0F, 0.0F);
            RenderSystem.disablePolygonOffset();
            RenderSystem.disableBlend();
            posestack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.depthMask(true);
        }
    }

    private void renderHitOutline(PoseStack pPoseStack, VertexConsumer pConsumer, Entity pEntity, double pCamX, double pCamY, double pCamZ, BlockPos pPos, BlockState pState) {
        double x;
        double y;
        double z;
        if (this.exactRenderCamera != null) {
            // Do not subtract two large absolute doubles here.  That loses the
            // camera's fractional position and makes the outline appear to snap
            // while the player moves within a block.
            x = this.exactRenderCamera.relativeX(pPos.getX());
            y = this.exactRenderCamera.relativeY(pPos.getY());
            z = this.exactRenderCamera.relativeZ(pPos.getZ());
        } else {
            x = CameraRelativePosition.of(SectorVec3.fromApproximate(pCamX, pCamY, pCamZ)).relativeX(pPos.getX());
            y = (double) pPos.getY() - pCamY;
            z = CameraRelativePosition.of(SectorVec3.fromApproximate(pCamX, pCamY, pCamZ)).relativeZ(pPos.getZ());
        }
        renderShape(pPoseStack, pConsumer, pState.getShape(this.level, pPos, CollisionContext.of(pEntity)), x, y, z, 0.0F, 0.0F, 0.0F, 0.4F);
    }

    public static void renderVoxelShape(PoseStack pPoseStack, VertexConsumer pConsumer, VoxelShape pShape, double pX, double pY, double pZ, float pRed, float pGreen, float pBlue, float pAlpha) {
        List<AABB> list = pShape.toAabbs();
        int i = Mth.ceil((double) list.size() / 3.0D);

        for (int j = 0; j < list.size(); ++j) {
            AABB aabb = list.get(j);
            float f = ((float) j % (float) i + 1.0F) / (float) i;
            float f1 = (float) (j / i);
            float f2 = f * (float) (f1 == 0.0F ? 1 : 0);
            float f3 = f * (float) (f1 == 1.0F ? 1 : 0);
            float f4 = f * (float) (f1 == 2.0F ? 1 : 0);
            renderShape(pPoseStack, pConsumer, Shapes.create(aabb.move(0.0D, 0.0D, 0.0D)), pX, pY, pZ, f2, f3, f4, 1.0F);
        }
    }

    private static void renderShape(PoseStack pPoseStack, VertexConsumer pConsumer, VoxelShape pShape, double pX, double pY, double pZ, float pRed, float pGreen, float pBlue, float pAlpha) {
        PoseStack.Pose posestack$pose = pPoseStack.last();
        pShape.forAllEdges((p_234280_, p_234281_, p_234282_, p_234283_, p_234284_, p_234285_) -> {
            float f = (float) (p_234283_ - p_234280_);
            float f1 = (float) (p_234284_ - p_234281_);
            float f2 = (float) (p_234285_ - p_234282_);
            float f3 = Mth.sqrt(f * f + f1 * f1 + f2 * f2);
            f /= f3;
            f1 /= f3;
            f2 /= f3;
            pConsumer.vertex(posestack$pose.pose(), (float) (p_234280_ + pX), (float) (p_234281_ + pY), (float) (p_234282_ + pZ)).color(pRed, pGreen, pBlue, pAlpha).normal(posestack$pose.normal(), f, f1, f2).endVertex();
            pConsumer.vertex(posestack$pose.pose(), (float) (p_234283_ + pX), (float) (p_234284_ + pY), (float) (p_234285_ + pZ)).color(pRed, pGreen, pBlue, pAlpha).normal(posestack$pose.normal(), f, f1, f2).endVertex();
        });
    }

    public static void renderLineBox(VertexConsumer pConsumer, double pMinX, double pMinY, double pMinZ, double pMaxX, double pMaxY, double pMaxZ, float pRed, float pGreen, float pBlue, float pAlpha) {
        renderLineBox(new PoseStack(), pConsumer, pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ, pRed, pGreen, pBlue, pAlpha, pRed, pGreen, pBlue);
    }

    public static void renderLineBox(PoseStack pPoseStack, VertexConsumer pConsumer, AABB pBox, float pRed, float pGreen, float pBlue, float pAlpha) {
        renderLineBox(pPoseStack, pConsumer, pBox.minX, pBox.minY, pBox.minZ, pBox.maxX, pBox.maxY, pBox.maxZ, pRed, pGreen, pBlue, pAlpha, pRed, pGreen, pBlue);
    }

    public static void renderLineBox(PoseStack pPoseStack, VertexConsumer pConsumer, double pMinX, double pMinY, double pMinZ, double pMaxX, double pMaxY, double pMaxZ, float pRed, float pGreen, float pBlue, float pAlpha) {
        renderLineBox(pPoseStack, pConsumer, pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ, pRed, pGreen, pBlue, pAlpha, pRed, pGreen, pBlue);
    }

    public static void renderLineBox(
            PoseStack pPoseStack, VertexConsumer pConsumer, double pMinX, double pMinY, double pMinZ, double pMaxX, double pMaxY, double pMaxZ, float pRed, float pGreen, float pBlue, float pAlpha, float pRed2, float pGreen2, float pBlue2) {
        Matrix4f matrix4f = pPoseStack.last().pose();
        Matrix3f matrix3f = pPoseStack.last().normal();
        float f = (float) pMinX;
        float f1 = (float) pMinY;
        float f2 = (float) pMinZ;
        float f3 = (float) pMaxX;
        float f4 = (float) pMaxY;
        float f5 = (float) pMaxZ;
        pConsumer.vertex(matrix4f, f, f1, f2).color(pRed, pGreen2, pBlue2, pAlpha).normal(matrix3f, 1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f1, f2).color(pRed, pGreen2, pBlue2, pAlpha).normal(matrix3f, 1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f1, f2).color(pRed2, pGreen, pBlue2, pAlpha).normal(matrix3f, 0.0F, 1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f4, f2).color(pRed2, pGreen, pBlue2, pAlpha).normal(matrix3f, 0.0F, 1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f1, f2).color(pRed2, pGreen2, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, 1.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f1, f5).color(pRed2, pGreen2, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, 1.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f1, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f4, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f4, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, -1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f4, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, -1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f4, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, 1.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f4, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, 1.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f4, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, -1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f1, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, -1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f1, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f1, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f1, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, -1.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f1, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, -1.0F).endVertex();
        pConsumer.vertex(matrix4f, f, f4, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f4, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 1.0F, 0.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f1, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f4, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 1.0F, 0.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f4, f2).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, 1.0F).endVertex();
        pConsumer.vertex(matrix4f, f3, f4, f5).color(pRed, pGreen, pBlue, pAlpha).normal(matrix3f, 0.0F, 0.0F, 1.0F).endVertex();
    }

    public static void addChainedFilledBoxVertices(BufferBuilder pBuilder, double pMinX, double pMinY, double pMinZ, double pMaxX, double pMaxY, double pMaxZ, float pRed, float pGreen, float pBlue, float pAlpha) {
        pBuilder.vertex(pMinX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMinY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMinX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMinZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
        pBuilder.vertex(pMaxX, pMaxY, pMaxZ).color(pRed, pGreen, pBlue, pAlpha).endVertex();
    }

    public void blockChanged(BlockGetter pLevel, BlockPos pPos, BlockState pOldState, BlockState pNewState, int pFlags) {
        this.setBlockDirty(pPos, (pFlags & 8) != 0);
    }

    private void setBlockDirty(BlockPos pPos, boolean pReRenderOnMainThread) {
        this.setBlocksDirty(pPos.getX(), pPos.getY(), pPos.getZ(), pPos.getX(), pPos.getY(), pPos.getZ(), pReRenderOnMainThread);
    }

    public void setBlocksDirty(long pMinX, int pMinY, long pMinZ, long pMaxX, int pMaxY, long pMaxZ) {
        this.setBlocksDirty(Int1088.fromLong(pMinX), pMinY, Int1088.fromLong(pMinZ), Int1088.fromLong(pMaxX), pMaxY, Int1088.fromLong(pMaxZ));
    }

    public void setBlocksDirty(Int1088 pMinX, int pMinY, Int1088 pMinZ, Int1088 pMaxX, int pMaxY, Int1088 pMaxZ) {
        this.setBlocksDirty(pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ, false);
    }

    private void setBlocksDirty(Int1088 pMinX, int pMinY, Int1088 pMinZ, Int1088 pMaxX, int pMaxY, Int1088 pMaxZ, boolean pReRenderOnMainThread) {
        Int1088 minX = WorldBounds.addBlockOffset(pMinX.compareTo(pMaxX) <= 0 ? pMinX : pMaxX, -1).shiftRight(4);
        Int1088 maxX = WorldBounds.addBlockOffset(pMinX.compareTo(pMaxX) >= 0 ? pMinX : pMaxX, 1).shiftRight(4);
        Int1088 minZ = WorldBounds.addBlockOffset(pMinZ.compareTo(pMaxZ) <= 0 ? pMinZ : pMaxZ, -1).shiftRight(4);
        Int1088 maxZ = WorldBounds.addBlockOffset(pMinZ.compareTo(pMaxZ) >= 0 ? pMinZ : pMaxZ, 1).shiftRight(4);
        long minY = (long) Math.min(pMinY, pMaxY) - 1L;
        long maxY = (long) Math.max(pMinY, pMaxY) + 1L;
        if (this.viewArea == null) return;
        if (this.viewArea.trySetDirtyRange(minX, minY >> 4, minZ, maxX, maxY >> 4, maxZ, pReRenderOnMainThread)) return;
        // Work is bounded by the allocated view, even for a world-sized invalidation.
        for (ChunkRenderDispatcher.RenderChunk chunk : this.viewArea.chunks) {
            BlockPos origin = chunk.getOrigin();
            Int1088 x = origin.getX().shiftRight(4);
            Int1088 z = origin.getZ().shiftRight(4);
            if (x.compareTo(minX) >= 0 && x.compareTo(maxX) <= 0 && z.compareTo(minZ) >= 0 && z.compareTo(maxZ) <= 0 && ((long) origin.getY() >> 4) >= (minY >> 4) && ((long) origin.getY() >> 4) <= (maxY >> 4))
                chunk.setDirty(pReRenderOnMainThread);
        }
    }

    public void setBlockDirty(BlockPos pPos, BlockState pOldState, BlockState pNewState) {
        if (this.minecraft.getModelManager().requiresRender(pOldState, pNewState)) {
            this.setBlocksDirty(pPos.getX(), pPos.getY(), pPos.getZ(), pPos.getX(), pPos.getY(), pPos.getZ());
        }
    }

    public void setSectionDirtyWithNeighbors(long pSectionX, int pSectionY, long pSectionZ) {
        this.setSectionDirtyWithNeighbors(Int1088.fromLong(pSectionX), pSectionY, Int1088.fromLong(pSectionZ));
    }

    public void setSectionDirtyWithNeighbors(Int1088 pSectionX, int pSectionY, Int1088 pSectionZ) {
        for (long zOffset = -1L; zOffset <= 1L; ++zOffset) {
            Int1088 sectionZ = WorldBounds.tryAddChunkOffset(pSectionZ, zOffset);
            if (sectionZ == null) continue;

            for (long xOffset = -1L; xOffset <= 1L; ++xOffset) {
                Int1088 sectionX = WorldBounds.tryAddChunkOffset(pSectionX, xOffset);
                if (sectionX == null) continue;

                for (int yOffset = -1; yOffset <= 1; ++yOffset) {
                    long sectionY = (long) pSectionY + yOffset;
                    if (sectionY >= Integer.MIN_VALUE && sectionY <= Integer.MAX_VALUE) this.setSectionDirty(sectionX, (int) sectionY, sectionZ);
                }
            }
        }
    }

    public void setSectionDirty(long pSectionX, int pSectionY, long pSectionZ) {
        this.setSectionDirty(Int1088.fromLong(pSectionX), pSectionY, Int1088.fromLong(pSectionZ));
    }

    public void setSectionDirty(Int1088 pSectionX, int pSectionY, Int1088 pSectionZ) {
        this.setSectionDirty(pSectionX, pSectionY, pSectionZ, false);
    }

    private void setSectionDirty(Int1088 pSectionX, int pSectionY, Int1088 pSectionZ, boolean pReRenderOnMainThread) {
        this.viewArea.setDirty(pSectionX, pSectionY, pSectionZ, pReRenderOnMainThread);
    }

    public void playStreamingMusic(@Nullable SoundEvent pSoundEvent, BlockPos pPos) {
        SoundInstance soundinstance = this.playingRecords.get(pPos);
        if (soundinstance != null) {
            this.minecraft.getSoundManager().stop(soundinstance);
            this.playingRecords.remove(pPos);
        }

        if (pSoundEvent != null) {
            RecordItem recorditem = RecordItem.getBySound(pSoundEvent);
            if (recorditem != null) {
                this.minecraft.gui.setNowPlaying(recorditem.getDisplayName());
            }

            SoundInstance simplesoundinstance = SimpleSoundInstance.forRecord(pSoundEvent, SectorVec3.fromBlockAndFraction(pPos.getX(), 0.0D, (double) pPos.getY(), pPos.getZ(), 0.0D));
            this.playingRecords.put(pPos, simplesoundinstance);
            this.minecraft.getSoundManager().play(simplesoundinstance);
        }

        this.notifyNearbyEntities(this.level, pPos, pSoundEvent != null);
    }

    private void notifyNearbyEntities(Level pLevel, BlockPos pPos, boolean pPlaying) {
        for (LivingEntity livingentity : pLevel.getEntitiesOfClass(LivingEntity.class, (new AABB(pPos)).inflate(3.0D))) {
            livingentity.setRecordPlayingNearby(pPos, pPlaying);
        }
    }

    /** Adds a particle without flattening its horizontal world origin to doubles. */
    public void addParticle(ParticleOptions options, boolean force, SectorVec3 position, double xd, double yd, double zd) {
        this.addParticle(options, force, false, position, xd, yd, zd);
    }

    /** Adds an exact particle and applies the limiter in camera-relative space. */
    public void addParticle(ParticleOptions options, boolean force, boolean alwaysVisible, SectorVec3 position, double xd, double yd, double zd) {
        try {
            this.addParticleInternal(options, force, alwaysVisible, position, xd, yd, zd);
        } catch (Throwable throwable) {
            CrashReport crashreport = CrashReport.forThrowable(throwable, "Exception while adding particle");
            CrashReportCategory crashreportcategory = crashreport.addCategory("Particle being added");
            crashreportcategory.setDetail("ID", Registry.PARTICLE_TYPE.getKey(options.getType()));
            crashreportcategory.setDetail("Parameters", options.writeToString());
            crashreportcategory.setDetail("Position", position::toString);
            throw new ReportedException(crashreport);
        }
    }

    private <T extends ParticleOptions> void addParticle(T options, SectorVec3 position, double xd, double yd, double zd) {
        this.addParticle(options, options.getType().getOverrideLimiter(), position, xd, yd, zd);
    }

    @Nullable
    private Particle addParticleInternal(ParticleOptions options, boolean force, double x, double y, double z, double xd, double yd, double zd) {
        return this.addParticleInternal(options, force, SectorVec3.fromApproximate(x, y, z), xd, yd, zd);
    }

    @Nullable
    private Particle addParticleInternal(ParticleOptions options, boolean force, SectorVec3 position, double xd, double yd, double zd) {
        return this.addParticleInternal(options, force, false, position, xd, yd, zd);
    }

    @Nullable
    private Particle addParticleInternal(ParticleOptions options, boolean force, boolean alwaysVisible, SectorVec3 position, double xd, double yd, double zd) {
        Camera camera = this.minecraft.gameRenderer.getMainCamera();
        if (this.minecraft != null && camera.isInitialized() && this.minecraft.particleEngine != null) {
            ParticleStatus particleStatus = this.calculateParticleLevel(alwaysVisible);
            if (force) {
                return this.minecraft.particleEngine.createParticle(options, position, xd, yd, zd);
            }
            SectorVec3 cameraPosition = camera.exactPosition();
            if (cameraPosition == null) {
                Vec3 legacyCameraPosition = camera.getPosition();
                cameraPosition = SectorVec3.fromApproximate(legacyCameraPosition.x, legacyCameraPosition.y, legacyCameraPosition.z);
            }
            if (position.distanceToSqr(cameraPosition) > 1024.0D || particleStatus == ParticleStatus.MINIMAL) {
                return null;
            }
            return this.minecraft.particleEngine.createParticle(options, position, xd, yd, zd);
        }
        return null;
    }

    private ParticleStatus calculateParticleLevel(boolean pDecreased) {
        ParticleStatus particlestatus = this.minecraft.options.particles().get();
        if (pDecreased && particlestatus == ParticleStatus.MINIMAL && this.level.random.nextInt(10) == 0) {
            particlestatus = ParticleStatus.DECREASED;
        }

        if (particlestatus == ParticleStatus.DECREASED && this.level.random.nextInt(3) == 0) {
            particlestatus = ParticleStatus.MINIMAL;
        }

        return particlestatus;
    }

    public void clear() {}

    public void globalLevelEvent(int pType, BlockPos pPos, int pData) {
        switch (pType) {
            case 1023:
            case 1028:
            case 1038:
                Camera camera = this.minecraft.gameRenderer.getMainCamera();
                if (camera.isInitialized()) {
                    SectorVec3 cameraPosition = camera.getExactPosition();
                    Vec3 delta = SectorVec3.fromBlockAndFraction(pPos.getX(), 0.0D, pPos.getY(), pPos.getZ(), 0.0D).relativeTo(cameraPosition);
                    double d0 = delta.x;
                    double d1 = delta.y;
                    double d2 = delta.z;
                    double d3 = Math.sqrt(d0 * d0 + d1 * d1 + d2 * d2);
                    SectorVec3 soundPosition = cameraPosition;
                    if (d3 > 0.0D) {
                        soundPosition = cameraPosition.add(d0 / d3 * 2.0D, d1 / d3 * 2.0D, d2 / d3 * 2.0D);
                    }

                    if (pType == 1023) {
                        this.level.playLocalSound(soundPosition, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1.0F, 1.0F, false);
                    } else if (pType == 1038) {
                        this.level.playLocalSound(soundPosition, SoundEvents.END_PORTAL_SPAWN, SoundSource.HOSTILE, 1.0F, 1.0F, false);
                    } else {
                        this.level.playLocalSound(soundPosition, SoundEvents.ENDER_DRAGON_DEATH, SoundSource.HOSTILE, 5.0F, 1.0F, false);
                    }
                }
            default:
        }
    }

    public void levelEvent(int pType, BlockPos pPos, int pData) {
        RandomSource randomsource = this.level.random;
        switch (pType) {
            case 1000:
                this.level.playLocalSound(pPos, SoundEvents.DISPENSER_DISPENSE, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                break;
            case 1001:
                this.level.playLocalSound(pPos, SoundEvents.DISPENSER_FAIL, SoundSource.BLOCKS, 1.0F, 1.2F, false);
                break;
            case 1002:
                this.level.playLocalSound(pPos, SoundEvents.DISPENSER_LAUNCH, SoundSource.BLOCKS, 1.0F, 1.2F, false);
                break;
            case 1003:
                this.level.playLocalSound(pPos, SoundEvents.ENDER_EYE_LAUNCH, SoundSource.NEUTRAL, 1.0F, 1.2F, false);
                break;
            case 1004:
                this.level.playLocalSound(pPos, SoundEvents.FIREWORK_ROCKET_SHOOT, SoundSource.NEUTRAL, 1.0F, 1.2F, false);
                break;
            case 1005:
                this.level.playLocalSound(pPos, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1006:
                this.level.playLocalSound(pPos, SoundEvents.WOODEN_DOOR_OPEN, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1007:
                this.level.playLocalSound(pPos, SoundEvents.WOODEN_TRAPDOOR_OPEN, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1008:
                this.level.playLocalSound(pPos, SoundEvents.FENCE_GATE_OPEN, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1009:
                if (pData == 0) {
                    this.level.playLocalSound(pPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 2.6F + (randomsource.nextFloat() - randomsource.nextFloat()) * 0.8F, false);
                } else if (pData == 1) {
                    this.level.playLocalSound(pPos, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 0.7F, 1.6F + (randomsource.nextFloat() - randomsource.nextFloat()) * 0.4F, false);
                }
                break;
            case 1010:
                if (Item.byId(pData) instanceof RecordItem) {
                    this.playStreamingMusic(((RecordItem) Item.byId(pData)).getSound(), pPos);
                } else {
                    this.playStreamingMusic((SoundEvent) null, pPos);
                }
                break;
            case 1011:
                this.level.playLocalSound(pPos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1012:
                this.level.playLocalSound(pPos, SoundEvents.WOODEN_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1013:
                this.level.playLocalSound(pPos, SoundEvents.WOODEN_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1014:
                this.level.playLocalSound(pPos, SoundEvents.FENCE_GATE_CLOSE, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1015:
                this.level.playLocalSound(pPos, SoundEvents.GHAST_WARN, SoundSource.HOSTILE, 10.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1016:
                this.level.playLocalSound(pPos, SoundEvents.GHAST_SHOOT, SoundSource.HOSTILE, 10.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1017:
                this.level.playLocalSound(pPos, SoundEvents.ENDER_DRAGON_SHOOT, SoundSource.HOSTILE, 10.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1018:
                this.level.playLocalSound(pPos, SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1019:
                this.level.playLocalSound(pPos, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1020:
                this.level.playLocalSound(pPos, SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1021:
                this.level.playLocalSound(pPos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1022:
                this.level.playLocalSound(pPos, SoundEvents.WITHER_BREAK_BLOCK, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1024:
                this.level.playLocalSound(pPos, SoundEvents.WITHER_SHOOT, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1025:
                this.level.playLocalSound(pPos, SoundEvents.BAT_TAKEOFF, SoundSource.NEUTRAL, 0.05F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1026:
                this.level.playLocalSound(pPos, SoundEvents.ZOMBIE_INFECT, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1027:
                this.level.playLocalSound(pPos, SoundEvents.ZOMBIE_VILLAGER_CONVERTED, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1029:
                this.level.playLocalSound(pPos, SoundEvents.ANVIL_DESTROY, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1030:
                this.level.playLocalSound(pPos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1031:
                this.level.playLocalSound(pPos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.3F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1032:
                this.minecraft.getSoundManager().play(SimpleSoundInstance.forLocalAmbience(SoundEvents.PORTAL_TRAVEL, randomsource.nextFloat() * 0.4F + 0.8F, 0.25F));
                break;
            case 1033:
                this.level.playLocalSound(pPos, SoundEvents.CHORUS_FLOWER_GROW, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                break;
            case 1034:
                this.level.playLocalSound(pPos, SoundEvents.CHORUS_FLOWER_DEATH, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                break;
            case 1035:
                this.level.playLocalSound(pPos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                break;
            case 1036:
                this.level.playLocalSound(pPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1037:
                this.level.playLocalSound(pPos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1039:
                this.level.playLocalSound(pPos, SoundEvents.PHANTOM_BITE, SoundSource.HOSTILE, 0.3F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1040:
                this.level.playLocalSound(pPos, SoundEvents.ZOMBIE_CONVERTED_TO_DROWNED, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1041:
                this.level.playLocalSound(pPos, SoundEvents.HUSK_CONVERTED_TO_ZOMBIE, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1042:
                this.level.playLocalSound(pPos, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 1.0F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1043:
                this.level.playLocalSound(pPos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1.0F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1044:
                this.level.playLocalSound(pPos, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 1.0F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1045:
                this.level.playLocalSound(pPos, SoundEvents.POINTED_DRIPSTONE_LAND, SoundSource.BLOCKS, 2.0F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1046:
                this.level.playLocalSound(pPos, SoundEvents.POINTED_DRIPSTONE_DRIP_LAVA_INTO_CAULDRON, SoundSource.BLOCKS, 2.0F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1047:
                this.level.playLocalSound(pPos, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, SoundSource.BLOCKS, 2.0F, this.level.random.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 1048:
                this.level.playLocalSound(pPos, SoundEvents.SKELETON_CONVERTED_TO_STRAY, SoundSource.HOSTILE, 2.0F, (randomsource.nextFloat() - randomsource.nextFloat()) * 0.2F + 1.0F, false);
                break;
            case 1500:
                ComposterBlock.handleFill(this.level, pPos, pData > 0);
                break;
            case 1501:
                this.level.playLocalSound(pPos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 2.6F + (randomsource.nextFloat() - randomsource.nextFloat()) * 0.8F, false);

                for (int k2 = 0; k2 < 8; ++k2) {
                    this.level.addParticle(ParticleTypes.LARGE_SMOKE, SectorVec3.fromBlockAndFraction(pPos.getX(), randomsource.nextDouble(), (double) pPos.getY() + 1.2D, pPos.getZ(), randomsource.nextDouble()), 0.0D, 0.0D, 0.0D);
                }
                break;
            case 1502:
                this.level.playLocalSound(pPos, SoundEvents.REDSTONE_TORCH_BURNOUT, SoundSource.BLOCKS, 0.5F, 2.6F + (randomsource.nextFloat() - randomsource.nextFloat()) * 0.8F, false);

                for (int j2 = 0; j2 < 5; ++j2) {
                    double localX = randomsource.nextDouble() * 0.6D + 0.2D;
                    double particleY = (double) pPos.getY() + randomsource.nextDouble() * 0.6D + 0.2D;
                    double localZ = randomsource.nextDouble() * 0.6D + 0.2D;
                    this.level.addParticle(ParticleTypes.SMOKE, SectorVec3.fromBlockAndFraction(pPos.getX(), localX, particleY, pPos.getZ(), localZ), 0.0D, 0.0D, 0.0D);
                }
                break;
            case 1503:
                this.level.playLocalSound(pPos, SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.BLOCKS, 1.0F, 1.0F, false);

                for (int i2 = 0; i2 < 16; ++i2) {
                    double localX = (5.0D + randomsource.nextDouble() * 6.0D) / 16.0D;
                    double localZ = (5.0D + randomsource.nextDouble() * 6.0D) / 16.0D;
                    this.level.addParticle(ParticleTypes.SMOKE, SectorVec3.fromBlockAndFraction(pPos.getX(), localX, (double) pPos.getY() + 0.8125D, pPos.getZ(), localZ), 0.0D, 0.0D, 0.0D);
                }
                break;
            case 1504:
                PointedDripstoneBlock.spawnDripParticle(this.level, pPos, this.level.getBlockState(pPos));
                break;
            case 1505:
                BoneMealItem.addGrowthParticles(this.level, pPos, pData);
                this.level.playLocalSound(pPos, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                break;
            case 2000:
                Direction direction1 = Direction.from3DDataValue(pData);
                long i1 = direction1.getStepX();
                int l1 = direction1.getStepY();
                long i3 = direction1.getStepZ();
                SectorVec3 basePosition = SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D + (double) i1 * 0.6D, (double) pPos.getY() + 0.5D + (double) l1 * 0.6D, pPos.getZ(), 0.5D + (double) i3 * 0.6D);

                for (int i4 = 0; i4 < 10; ++i4) {
                    double d31 = randomsource.nextDouble() * 0.2D + 0.01D;
                    double localX = (double) i1 * 0.01D + (randomsource.nextDouble() - 0.5D) * (double) i3 * 0.5D;
                    double localY = (double) l1 * 0.01D + (randomsource.nextDouble() - 0.5D) * (double) l1 * 0.5D;
                    double localZ = (double) i3 * 0.01D + (randomsource.nextDouble() - 0.5D) * (double) i1 * 0.5D;
                    double d6 = (double) i1 * d31 + randomsource.nextGaussian() * 0.01D;
                    double d7 = (double) l1 * d31 + randomsource.nextGaussian() * 0.01D;
                    double d8 = (double) i3 * d31 + randomsource.nextGaussian() * 0.01D;
                    this.addParticle(ParticleTypes.SMOKE, basePosition.add(localX, localY, localZ), d6, d7, d8);
                }
                break;
            case 2001:
                BlockState blockstate = Block.stateById(pData);
                if (!blockstate.isAir()) {
                    SoundType soundtype = blockstate.getSoundType();
                    this.level.playLocalSound(pPos, soundtype.getBreakSound(), SoundSource.BLOCKS, (soundtype.getVolume() + 1.0F) / 2.0F, soundtype.getPitch() * 0.8F, false);
                }

                this.level.addDestroyBlockEffect(pPos, blockstate);
                break;
            case 2002:
            case 2007:
                SectorVec3 potionPosition = SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, (double) pPos.getY(), pPos.getZ(), 0.5D);

                for (int l = 0; l < 8; ++l) {
                    this.addParticle(
                            new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.SPLASH_POTION)), potionPosition, randomsource.nextGaussian() * 0.15D, randomsource.nextDouble() * 0.2D, randomsource.nextGaussian() * 0.15D);
                }

                float f4 = (float) (pData >> 16 & 255) / 255.0F;
                float f6 = (float) (pData >> 8 & 255) / 255.0F;
                float f8 = (float) (pData >> 0 & 255) / 255.0F;
                ParticleOptions particleoptions = pType == 2007 ? ParticleTypes.INSTANT_EFFECT : ParticleTypes.EFFECT;

                for (int j3 = 0; j3 < 100; ++j3) {
                    double d21 = randomsource.nextDouble() * 4.0D;
                    double d26 = randomsource.nextDouble() * Math.PI * 2.0D;
                    double d30 = Math.cos(d26) * d21;
                    double d2 = 0.01D + randomsource.nextDouble() * 0.5D;
                    double d4 = Math.sin(d26) * d21;
                    Particle particle = this.addParticleInternal(particleoptions, particleoptions.getType().getOverrideLimiter(), potionPosition.add(d30 * 0.1D, 0.3D, d4 * 0.1D), d30, d2, d4);
                    if (particle != null) {
                        float f3 = 0.75F + randomsource.nextFloat() * 0.25F;
                        particle.setColor(f4 * f3, f6 * f3, f8 * f3);
                        particle.setPower((float) d21);
                    }
                }

                this.level.playLocalSound(pPos, SoundEvents.SPLASH_POTION_BREAK, SoundSource.NEUTRAL, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                break;
            case 2003:
                SectorVec3 eyePosition = SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, (double) pPos.getY(), pPos.getZ(), 0.5D);

                for (int l3 = 0; l3 < 8; ++l3) {
                    this.addParticle(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.ENDER_EYE)), eyePosition, randomsource.nextGaussian() * 0.15D, randomsource.nextDouble() * 0.2D, randomsource.nextGaussian() * 0.15D);
                }

                for (double d20 = 0.0D; d20 < (Math.PI * 2D); d20 += 0.15707963267948966D) {
                    SectorVec3 portalPosition = eyePosition.add(Math.cos(d20) * 5.0D, -0.4D, Math.sin(d20) * 5.0D);
                    this.addParticle(ParticleTypes.PORTAL, portalPosition, Math.cos(d20) * -5.0D, 0.0D, Math.sin(d20) * -5.0D);
                    this.addParticle(ParticleTypes.PORTAL, portalPosition, Math.cos(d20) * -7.0D, 0.0D, Math.sin(d20) * -7.0D);
                }
                break;
            case 2004:
                for (int k = 0; k < 20; ++k) {
                    SectorVec3 position =
                            SectorVec3.fromBlockAndFraction(
                                    pPos.getX(), 0.5D + (randomsource.nextDouble() - 0.5D) * 2.0D, (double) pPos.getY() + 0.5D + (randomsource.nextDouble() - 0.5D) * 2.0D, pPos.getZ(), 0.5D + (randomsource.nextDouble() - 0.5D) * 2.0D);
                    this.level.addParticle(ParticleTypes.SMOKE, position, 0.0D, 0.0D, 0.0D);
                    this.level.addParticle(ParticleTypes.FLAME, position, 0.0D, 0.0D, 0.0D);
                }
                break;
            case 2005:
                BoneMealItem.addGrowthParticles(this.level, pPos, pData);
                break;
            case 2006:
                for (int k1 = 0; k1 < 200; ++k1) {
                    float f7 = randomsource.nextFloat() * 4.0F;
                    float f10 = randomsource.nextFloat() * ((float) Math.PI * 2F);
                    double d16 = (double) (Mth.cos(f10) * f7);
                    double d23 = 0.01D + randomsource.nextDouble() * 0.5D;
                    double d29 = (double) (Mth.sin(f10) * f7);
                    Particle particle1 = this.addParticleInternal(ParticleTypes.DRAGON_BREATH, false, SectorVec3.fromBlockAndFraction(pPos.getX(), d16 * 0.1D, (double) pPos.getY() + 0.3D, pPos.getZ(), d29 * 0.1D), d16, d23, d29);
                    if (particle1 != null) {
                        particle1.setPower(f7);
                    }
                }

                if (pData == 1) {
                    this.level.playLocalSound(pPos, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.HOSTILE, 1.0F, randomsource.nextFloat() * 0.1F + 0.9F, false);
                }
                break;
            case 2008:
                this.level.addParticle(ParticleTypes.EXPLOSION, SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, (double) pPos.getY() + 0.5D, pPos.getZ(), 0.5D), 0.0D, 0.0D, 0.0D);
                break;
            case 2009:
                for (int j1 = 0; j1 < 8; ++j1) {
                    this.level.addParticle(ParticleTypes.CLOUD, SectorVec3.fromBlockAndFraction(pPos.getX(), randomsource.nextDouble(), (double) pPos.getY() + 1.2D, pPos.getZ(), randomsource.nextDouble()), 0.0D, 0.0D, 0.0D);
                }
                break;
            case 3000:
                this.level.addParticle(ParticleTypes.EXPLOSION_EMITTER, true, SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, (double) pPos.getY() + 0.5D, pPos.getZ(), 0.5D), 0.0D, 0.0D, 0.0D);
                this.level.playLocalSound(pPos, SoundEvents.END_GATEWAY_SPAWN, SoundSource.BLOCKS, 10.0F, (1.0F + (this.level.random.nextFloat() - this.level.random.nextFloat()) * 0.2F) * 0.7F, false);
                break;
            case 3001:
                this.level.playLocalSound(pPos, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 64.0F, 0.8F + this.level.random.nextFloat() * 0.3F, false);
                break;
            case 3002:
                if (pData >= 0 && pData < Direction.Axis.VALUES.length) {
                    ParticleUtils.spawnParticlesAlongAxis(Direction.Axis.VALUES[pData], this.level, pPos, 0.125D, ParticleTypes.ELECTRIC_SPARK, UniformInt.of(10, 19));
                } else {
                    ParticleUtils.spawnParticlesOnBlockFaces(this.level, pPos, ParticleTypes.ELECTRIC_SPARK, UniformInt.of(3, 5));
                }
                break;
            case 3003:
                ParticleUtils.spawnParticlesOnBlockFaces(this.level, pPos, ParticleTypes.WAX_ON, UniformInt.of(3, 5));
                this.level.playLocalSound(pPos, SoundEvents.HONEYCOMB_WAX_ON, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                break;
            case 3004:
                ParticleUtils.spawnParticlesOnBlockFaces(this.level, pPos, ParticleTypes.WAX_OFF, UniformInt.of(3, 5));
                break;
            case 3005:
                ParticleUtils.spawnParticlesOnBlockFaces(this.level, pPos, ParticleTypes.SCRAPE, UniformInt.of(3, 5));
                break;
            case 3006:
                int i = pData >> 6;
                if (i > 0) {
                    if (randomsource.nextFloat() < 0.3F + (float) i * 0.1F) {
                        float f5 = 0.15F + 0.02F * (float) i * (float) i * randomsource.nextFloat();
                        float f = 0.4F + 0.3F * (float) i * randomsource.nextFloat();
                        this.level.playLocalSound(pPos, SoundEvents.SCULK_BLOCK_CHARGE, SoundSource.BLOCKS, f5, f, false);
                    }

                    byte b0 = (byte) (pData & 63);
                    IntProvider intprovider = UniformInt.of(0, i);
                    float f1 = 0.005F;
                    Supplier<Vec3> supplier =
                            () -> {
                                return new Vec3(
                                        Mth.nextDouble(randomsource, (double) -0.005F, (double) 0.005F), Mth.nextDouble(randomsource, (double) -0.005F, (double) 0.005F), Mth.nextDouble(randomsource, (double) -0.005F, (double) 0.005F));
                            };
                    if (b0 == 0) {
                        for (Direction direction : Direction.values()) {
                            float f2 = direction == Direction.DOWN ? (float) Math.PI : 0.0F;
                            double d1 = direction.getAxis() == Direction.Axis.Y ? 0.65D : 0.57D;
                            ParticleUtils.spawnParticlesOnBlockFace(this.level, pPos, new SculkChargeParticleOptions(f2), intprovider, direction, supplier, d1);
                        }
                    } else {
                        for (Direction direction2 : MultifaceBlock.unpack(b0)) {
                            float f13 = direction2 == Direction.UP ? (float) Math.PI : 0.0F;
                            double d28 = 0.35D;
                            ParticleUtils.spawnParticlesOnBlockFace(this.level, pPos, new SculkChargeParticleOptions(f13), intprovider, direction2, supplier, 0.35D);
                        }
                    }
                } else {
                    this.level.playLocalSound(pPos, SoundEvents.SCULK_BLOCK_CHARGE, SoundSource.BLOCKS, 1.0F, 1.0F, false);
                    boolean flag = this.level.getBlockState(pPos).isCollisionShapeFullBlock(this.level, pPos);
                    int l2 = flag ? 40 : 20;
                    float f9 = flag ? 0.45F : 0.25F;
                    float f11 = 0.07F;

                    for (int k3 = 0; k3 < l2; ++k3) {
                        float f12 = 2.0F * randomsource.nextFloat() - 1.0F;
                        float f14 = 2.0F * randomsource.nextFloat() - 1.0F;
                        float f15 = 2.0F * randomsource.nextFloat() - 1.0F;
                        this.level.addParticle(
                                ParticleTypes.SCULK_CHARGE_POP,
                                SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D + (double) (f12 * f9), (double) pPos.getY() + 0.5D + (double) (f14 * f9), pPos.getZ(), 0.5D + (double) (f15 * f9)),
                                (double) (f12 * 0.07F),
                                (double) (f14 * 0.07F),
                                (double) (f15 * 0.07F));
                    }
                }
                break;
            case 3007:
                for (int j = 0; j < 10; ++j) {
                    this.level.addParticle(new ShriekParticleOption(j * 5), false, SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, (double) pPos.getY() + SculkShriekerBlock.TOP_Y, pPos.getZ(), 0.5D), 0.0D, 0.0D, 0.0D);
                }

                this.level.playLocalSound(
                        SectorVec3.fromBlockAndFraction(pPos.getX(), 0.5D, (double) pPos.getY() + SculkShriekerBlock.TOP_Y, pPos.getZ(), 0.5D),
                        SoundEvents.SCULK_SHRIEKER_SHRIEK,
                        SoundSource.BLOCKS,
                        2.0F,
                        0.6F + this.level.random.nextFloat() * 0.4F,
                        false);
        }
    }

    public void destroyBlockProgress(int pBreakerId, BlockPos pPos, int pProgress) {
        if (pProgress >= 0 && pProgress < 10) {
            BlockDestructionProgress blockdestructionprogress1 = this.destroyingBlocks.get(pBreakerId);
            if (blockdestructionprogress1 != null) {
                this.removeProgress(blockdestructionprogress1);
            }

            if (blockdestructionprogress1 == null || !blockdestructionprogress1.getPos().equals(pPos)) {
                blockdestructionprogress1 = new BlockDestructionProgress(pBreakerId, pPos);
                this.destroyingBlocks.put(pBreakerId, blockdestructionprogress1);
            }

            blockdestructionprogress1.setProgress(pProgress);
            blockdestructionprogress1.updateTick(this.ticks);
            if (!this.destructionProgress.containsKey(pPos)) this.refreshBlockEntityModel(pPos);
            this.destructionProgress
                    .computeIfAbsent(
                            blockdestructionprogress1.getPos(),
                            p_234254_ -> {
                                return Sets.newTreeSet();
                            })
                    .add(blockdestructionprogress1);
        } else {
            BlockDestructionProgress blockdestructionprogress = this.destroyingBlocks.remove(pBreakerId);
            if (blockdestructionprogress != null) {
                this.removeProgress(blockdestructionprogress);
            }
        }
    }

    public boolean hasRenderedAllChunks() {
        return this.chunkRenderDispatcher.isQueueEmpty();
    }

    public void needsUpdate() {
        this.needsFullRenderChunkUpdate = true;
        this.generateClouds = true;
    }

    public void updateGlobalBlockEntities(Collection<BlockEntity> pBlockEntitiesToRemove, Collection<BlockEntity> pBlockEntitiesToAdd) {
        synchronized (this.globalBlockEntities) {
            this.globalBlockEntities.removeAll(pBlockEntitiesToRemove);
            this.globalBlockEntities.addAll(pBlockEntitiesToAdd);
        }
    }

    public static int getLightColor(BlockAndTintGetter pLevel, BlockPos pPos) {
        return getLightColor(pLevel, pLevel.getBlockState(pPos), pPos);
    }

    public static int getLightColor(BlockAndTintGetter pLevel, BlockState pState, BlockPos pPos) {
        if (pState.emissiveRendering(pLevel, pPos)) {
            return 15728880;
        } else {
            int i = pLevel.getBrightness(LightLayer.SKY, pPos);
            int j = pLevel.getBrightness(LightLayer.BLOCK, pPos);
            int k = pState.getLightEmission();
            if (j < k) {
                j = k;
            }

            return i << 20 | j << 4;
        }
    }

    public boolean isChunkCompiled(BlockPos pPos) {
        ChunkRenderDispatcher.RenderChunk chunkrenderdispatcher$renderchunk = this.viewArea.getRenderChunkAt(pPos);
        return chunkrenderdispatcher$renderchunk != null && chunkrenderdispatcher$renderchunk.compiled != ChunkRenderDispatcher.CompiledChunk.UNCOMPILED;
    }

    private boolean isEntityChunkCompiled(BlockPos pos) {
        ChunkRenderDispatcher.RenderChunk chunk = this.viewArea.getPublishedRenderChunkAt(pos);
        return chunk != null && chunk.getCompiledChunk() != ChunkRenderDispatcher.CompiledChunk.UNCOMPILED;
    }

    @Nullable
    public RenderTarget entityTarget() {
        return this.entityTarget;
    }

    @Nullable
    public RenderTarget getTranslucentTarget() {
        return this.translucentTarget;
    }

    @Nullable
    public RenderTarget getItemEntityTarget() {
        return this.itemEntityTarget;
    }

    @Nullable
    public RenderTarget getParticlesTarget() {
        return this.particlesTarget;
    }

    @Nullable
    public RenderTarget getWeatherTarget() {
        return this.weatherTarget;
    }

    @Nullable
    public RenderTarget getCloudsTarget() {
        return this.cloudsTarget;
    }

    @OnlyIn(Dist.CLIENT)
    private static final class DirtyTerrainTile {
        private static final int SIZE = 64;
        private final BlockPos min;
        private final SectorAABB bounds;
        private final Set<ChunkRenderDispatcher.RenderChunk> sections = new LinkedHashSet<>();

        private DirtyTerrainTile(BlockPos min) {
            this.min = min;
            this.bounds = SectorAABB.of(min.getX(), 0, min.getY(), min.getZ(), 0,
                    min.getX(), SIZE, (double) min.getY() + SIZE, min.getZ(), SIZE);
        }

        private boolean contains(BlockPos origin) {
            return (origin.getY() & -SIZE) == this.min.getY()
                    && origin.getX().equalsIgnoringLowBits(this.min.getX(), 6)
                    && origin.getZ().equalsIgnoringLowBits(this.min.getZ(), 6);
        }
    }

    @OnlyIn(Dist.CLIENT)
    static class RenderChunkInfo {
        final ChunkRenderDispatcher.RenderChunk chunk;
        final int slotRevision;
        private boolean visited;
        private byte sourceDirections;
        private byte oppositeSourceDirections;
        byte directions;
        final int step;

        RenderChunkInfo(ChunkRenderDispatcher.RenderChunk pChunk, @Nullable Direction pSourceDirection, int pStep) {
            this.chunk = pChunk;
            this.slotRevision = pChunk.terrainSlotRevision();
            if (pSourceDirection != null) {
                this.addSourceDirection(pSourceDirection);
            }

            this.step = pStep;
        }

        boolean currentSlot() {
            return this.slotRevision == this.chunk.terrainSlotRevision();
        }

        public void setDirections(byte pDir, Direction pFacing) {
            this.directions = (byte) (this.directions | pDir | 1 << pFacing.ordinal());
        }

        public boolean hasDirection(Direction pFacing) {
            return (this.directions & 1 << pFacing.ordinal()) > 0;
        }

        public void addSourceDirection(Direction pDirection) {
            this.sourceDirections = (byte) (this.sourceDirections | 1 << pDirection.ordinal());
            this.oppositeSourceDirections = (byte) (this.oppositeSourceDirections | 1 << pDirection.getOpposite().ordinal());
        }

        public boolean hasSourceDirection(int pDirectionIndex) {
            return (this.sourceDirections & 1 << pDirectionIndex) > 0;
        }

        public boolean hasSourceDirections() {
            return this.sourceDirections != 0;
        }

        int getOppositeSourceDirections() {
            return this.oppositeSourceDirections;
        }

    }

    @OnlyIn(Dist.CLIENT)
    static class RenderChunkStorage {
        public final LevelRenderer.RenderInfoMap renderInfoMap;
        public final ObjectArrayList<RenderChunkInfo> walk;

        public RenderChunkStorage(int pSize) {
            this.renderInfoMap = new LevelRenderer.RenderInfoMap(pSize);
            this.walk = new ObjectArrayList<>();
        }
    }

    @OnlyIn(Dist.CLIENT)
    static class RenderInfoMap {
        private final LevelRenderer.RenderChunkInfo[] infos;

        RenderInfoMap(int pSize) {
            this.infos = new LevelRenderer.RenderChunkInfo[pSize];
        }

        public void put(ChunkRenderDispatcher.RenderChunk pRenderChunk, LevelRenderer.RenderChunkInfo pInfo) {
            this.infos[pRenderChunk.index] = pInfo;
        }

        @Nullable
        public LevelRenderer.RenderChunkInfo get(ChunkRenderDispatcher.RenderChunk pRenderChunk) {
            int i = pRenderChunk.index;
            return i >= 0 && i < this.infos.length ? this.infos[i] : null;
        }
    }

    @OnlyIn(Dist.CLIENT)
    public static class TransparencyShaderException extends RuntimeException {
        public TransparencyShaderException(String pMessage, Throwable pCause) {
            super(pMessage, pCause);
        }
    }
}
