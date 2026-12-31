package net.minecraft.world.level.levelgen;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.Sets;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Lifecycle;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.core.Registry;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.apache.commons.lang3.mutable.MutableObject;

public final class NoiseBasedChunkGenerator extends ChunkGenerator {
    public static final Codec<NoiseBasedChunkGenerator> CODEC =
            RecordCodecBuilder.<NoiseBasedChunkGenerator>create(p_224323_ -> {
                return commonCodec(p_224323_)
                        .and(
                                p_224323_.group(
                                        RegistryOps.retrieveRegistry(Registry.NOISE_REGISTRY)
                                                .forGetter(p_188716_ -> {
                                                    return p_188716_.noises;
                                                }),
                                        BiomeSource.CODEC
                                                .fieldOf("biome_source")
                                                .forGetter(p_188711_ -> {
                                                    return p_188711_.biomeSource;
                                                }),
                                        NoiseGeneratorSettings.CODEC
                                                .fieldOf("settings")
                                                .forGetter(p_224278_ -> {
                                                    return p_224278_.settings;
                                                })))
                        .apply(p_224323_, p_224323_.stable(NoiseBasedChunkGenerator::new));
            }).comapFlatMap(NoiseBasedChunkGenerator::validateSettings, Function.identity());
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    protected final BlockState defaultBlock;
    private final Registry<NormalNoise.NoiseParameters> noises;
    protected final Holder<NoiseGeneratorSettings> settings;
    private final Aquifer.FluidPicker globalFluidPicker;

    private DataResult<NoiseBasedChunkGenerator> validateSettings() {
        if (!(stable(NoiseGeneratorSettings.OVERWORLD) || stable(NoiseGeneratorSettings.LARGE_BIOMES) || stable(NoiseGeneratorSettings.AMPLIFIED)
                || stable(NoiseGeneratorSettings.NETHER) || stable(NoiseGeneratorSettings.END))) {
            return DataResult.error("Unsupported terrain settings: " + settings.unwrapKey());
        }
        return DataResult.success(this, Lifecycle.stable());
    }

    boolean hasBuiltInBiomes() {
        return this.biomeSource.possibleBiomes().stream()
                .allMatch(biome -> biome.unwrapKey().filter(BuiltinRegistries.BIOME::containsKey).isPresent());
    }

    public NoiseBasedChunkGenerator(Registry<StructureSet> p_224206_, Registry<NormalNoise.NoiseParameters> p_224207_, BiomeSource p_224208_, Holder<NoiseGeneratorSettings> p_224209_) {
        super(p_224206_, Optional.empty(), p_224208_);
        this.noises = p_224207_;
        this.settings = p_224209_;
        NoiseGeneratorSettings noisegeneratorsettings = this.settings.value();
        this.defaultBlock = noisegeneratorsettings.defaultBlock();
        Aquifer.FluidStatus aquifer$fluidstatus = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
        int i = noisegeneratorsettings.seaLevel();
        Aquifer.FluidStatus aquifer$fluidstatus1 = new Aquifer.FluidStatus(i, noisegeneratorsettings.defaultFluid());
        Aquifer.FluidStatus aquifer$fluidstatus2 = new Aquifer.FluidStatus(DimensionType.MIN_Y * 2, Blocks.AIR.defaultBlockState());
        this.globalFluidPicker =
                (p_224274_, p_224275_, p_224276_) -> {
                    return p_224275_ < Math.min(-54, i) ? aquifer$fluidstatus : aquifer$fluidstatus1;
                };
    }

    public CompletableFuture<ChunkAccess> createBiomes(Registry<Biome> pBiomeRegistry, Executor pExecutor, RandomState pRandom, Blender pBlender, StructureManager pStructureManager, ChunkAccess pChunk) {
        return CompletableFuture.supplyAsync(
                Util.wrapThreadWithTaskName(
                        "init_biomes",
                        () -> {
                            this.doCreateBiomes(pBlender, pRandom, pStructureManager, pChunk);
                            return pChunk;
                        }),
                GenerationContext.capture(Util.backgroundExecutor()));
    }

    private void doCreateBiomes(Blender pBlender, RandomState pRandom, StructureManager pStructureManager, ChunkAccess pChunk) {
        BiomeResolver biomeresolver = BelowZeroRetrogen.getBiomeResolver(pBlender.getBiomeResolver(this.biomeSource), pChunk);
        if (this.biomeSource instanceof FixedBiomeSource) {
            pChunk.fillBiomesFromNoise(biomeresolver, pRandom.sampler());
            return;
        }
        NoiseChunk noisechunk = pChunk.getOrCreateNoiseChunk(c -> this.createNoiseChunk(c, pStructureManager, pBlender, pRandom));
        Climate.Sampler sampler = noisechunk.cachedClimateSampler(pRandom.router(), this.settings.value().spawnTarget());
        pChunk.fillBiomesFromNoise(biomeresolver, sampler);
    }

    private NoiseChunk createNoiseChunk(ChunkAccess pChunk, StructureManager pStructureManager, Blender pBlender, RandomState pRandom) {
        return NoiseChunk.forChunk(pChunk, pRandom, Beardifier.forStructuresInChunk(pStructureManager, pChunk.getPos()), this.settings.value(), this.globalFluidPicker, pBlender);
    }

    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    public Holder<NoiseGeneratorSettings> generatorSettings() {
        return this.settings;
    }

    public boolean stable(ResourceKey<NoiseGeneratorSettings> pSettings) {
        return this.settings.is(pSettings);
    }

    public int getBaseHeight(long pX, long pZ, Heightmap.Types pType, LevelHeightAccessor pLevel, RandomState pRandom) {
        return this.iterateNoiseColumn(pLevel, pRandom, pX, pZ, (MutableObject<NoiseColumn>) null, pType.isOpaque()).orElse(pLevel.getMinBuildHeight());
    }

    public NoiseColumn getBaseColumn(long pX, long pZ, LevelHeightAccessor pHeight, RandomState pRandom) {
        MutableObject<NoiseColumn> mutableobject = new MutableObject<>();
        this.iterateNoiseColumn(pHeight, pRandom, pX, pZ, mutableobject, (Predicate<BlockState>) null);
        return mutableobject.getValue();
    }

    public int getBaseHeight(Int1088 x, Int1088 z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return iterateNoiseColumn(level, random, x, z, null, type.isOpaque()).orElse(level.getMinBuildHeight());
    }

    public NoiseColumn getBaseColumn(Int1088 x, Int1088 z, LevelHeightAccessor level, RandomState random) {
        MutableObject<NoiseColumn> column = new MutableObject<>();
        iterateNoiseColumn(level, random, x, z, column, null);
        return column.getValue();
    }

    private static volatile boolean wrapRouterDebugInfo;

    /**
     * Toggles the multiline NoiseRouter section shown on the debug screen.
     *
     * @return the newly selected state
     */
    public static boolean toggleWrapRouterDebugInfo() {
        wrapRouterDebugInfo = !wrapRouterDebugInfo;
        return wrapRouterDebugInfo;
    }

    public void addDebugScreenInfo(List<String> pInfo, RandomState pRandom, BlockPos pPos) {
        DecimalFormat decimalformat = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
        NoiseRouter noiserouter = pRandom.router();
        DensityFunction.SinglePointContext densityfunction$singlepointcontext = new DensityFunction.SinglePointContext(pPos.getX(), pPos.getY(), pPos.getZ());
        if (this.stable(NoiseGeneratorSettings.END)) {
            // The End only uses the island field (stored in erosion) and the density fields.
            double islands = noiserouter.erosion().compute(densityfunction$singlepointcontext);
            double initial = noiserouter.initialDensityWithoutJaggedness().compute(densityfunction$singlepointcontext);
            double density = noiserouter.finalDensity().compute(densityfunction$singlepointcontext);
            if (wrapRouterDebugInfo) {
                pInfo.add("(Verbose) NoiseRouter: ");
                pInfo.add("Erosion: " + formatDebugValue(decimalformat, islands, 1.5D));
                pInfo.add("Initial Density: " + formatDebugValue(decimalformat, initial, -25.0D, 2.0D));
                pInfo.add("Final Density: " + formatDebugValue(decimalformat, density, 3.0D));
            } else {
                pInfo.add("NoiseRouter E: " + formatDebugValue(decimalformat, islands, 1.5D) + " AS: " + formatDebugValue(decimalformat, initial, -25.0D, 2.0D) + " N: " + formatDebugValue(decimalformat, density, 3.0D));
            }
            return;
        }
        if (this.stable(NoiseGeneratorSettings.NETHER)) {
            // Nether routing only uses climate temperature/vegetation and final density.
            double temperature = noiserouter.temperature().compute(densityfunction$singlepointcontext);
            double vegetation = noiserouter.vegetation().compute(densityfunction$singlepointcontext);
            double density = noiserouter.finalDensity().compute(densityfunction$singlepointcontext);
            if (wrapRouterDebugInfo) {
                pInfo.add("(Verbose) NoiseRouter: ");
                pInfo.add("Temperature: " + formatDebugValue(decimalformat, temperature, 1.5D));
                pInfo.add("Vegetation: " + formatDebugValue(decimalformat, vegetation, 1.5D));
                pInfo.add("Final Density: " + formatDebugValue(decimalformat, density, 3.0D));
            } else {
                pInfo.add("NoiseRouter T: " + formatDebugValue(decimalformat, temperature, 1.5D) + " V: " + formatDebugValue(decimalformat, vegetation, 1.5D) + " N: " + formatDebugValue(decimalformat, density, 3.0D));
            }
            WorldgenDiagnostics.append(pInfo, pRandom, pPos, this.settings);
            return;
        }
        double d0 = noiserouter.ridges().compute(densityfunction$singlepointcontext);
        double d1 = noiserouter.temperature().compute(densityfunction$singlepointcontext);
        double d2 = noiserouter.vegetation().compute(densityfunction$singlepointcontext);
        double d3 = noiserouter.continents().compute(densityfunction$singlepointcontext);
        double d4 = noiserouter.erosion().compute(densityfunction$singlepointcontext);
        double d5 = noiserouter.depth().compute(densityfunction$singlepointcontext);
        double d6 = debugPeaksAndValleys(d0);
        double d7 = noiserouter.initialDensityWithoutJaggedness().compute(densityfunction$singlepointcontext);
        double d8 = noiserouter.finalDensity().compute(densityfunction$singlepointcontext);
        boolean flag = this.stable(NoiseGeneratorSettings.END);
        if (wrapRouterDebugInfo) {
            pInfo.add("(Verbose) NoiseRouter: ");
            pInfo.add("Temperature: " + formatDebugValue(decimalformat, d1, 1.5D));
            pInfo.add("Vegetation: " + formatDebugValue(decimalformat, d2, 1.5D));
            pInfo.add("Continents: " + formatDebugValue(decimalformat, d3, 1.5D));
            pInfo.add("Erosion: " + formatDebugValue(decimalformat, d4, 1.5D));
            pInfo.add("Depth: " + formatDebugValue(decimalformat, d5, 2.5D));
            pInfo.add("Weirdness: " + formatDebugValue(decimalformat, d0, 1.5D));
            pInfo.add("Peaks & Valleys: " + formatDebugValue(decimalformat, d6, 1.0D));
            pInfo.add("Initial Density: " + formatDebugValue(decimalformat, d7, flag ? -25.0D : -64.0D, flag ? 2.0D : 64.0D));
            pInfo.add("Final Density: " + formatDebugValue(decimalformat, d8, 3.0D));
        } else {
            pInfo.add(
                    "NoiseRouter T: "
                            + formatDebugValue(decimalformat, d1, 1.5D)
                            + " V: "
                            + formatDebugValue(decimalformat, d2, 1.5D)
                            + " C: "
                            + formatDebugValue(decimalformat, d3, 1.5D)
                            + " E: "
                            + formatDebugValue(decimalformat, d4, 1.5D));
            pInfo.add(
                    " D: "
                            + formatDebugValue(decimalformat, d5, 2.5D)
                            + " W: "
                            + formatDebugValue(decimalformat, d0, 1.5D)
                            + " PV: "
                            + formatDebugValue(decimalformat, d6, 1.0D)
                            + " AS: "
                            + formatDebugValue(decimalformat, d7, flag ? -25.0D : -64.0D, flag ? 2.0D : 64.0D)
                            + " N: "
                            + formatDebugValue(decimalformat, d8, 3.0D));
        }
        WorldgenDiagnostics.append(pInfo, pRandom, pPos, this.settings);
    }

    // Match the folded-ridges density function without narrowing the debug value to float.
    // The float helper is also used by worldgen; leave its behavior unchanged.
    static double debugPeaksAndValleys(double weirdness) {
        return -(Math.abs(Math.abs(weirdness) - 2.0D / 3.0D) - 1.0D / 3.0D) * 3.0D;
    }

    private static String formatDebugValue(DecimalFormat p_224307_, double p_224308_, double p_224309_) {
        return formatDebugValue(p_224307_, p_224308_, -p_224309_, p_224309_);
    }

    static String formatDebugValue(DecimalFormat format, double value, double min, double max) {
        if (Double.isFinite(value) && value >= min && value <= max) {
            return format.format(value);
        }
        return ChatFormatting.RED + BlendedNoise.formatScientific(value) + ChatFormatting.RESET;
    }

    private OptionalInt iterateNoiseColumn(LevelHeightAccessor pLevel, RandomState pRandom, long pX, long pZ, @Nullable MutableObject<NoiseColumn> pColumn, @Nullable Predicate<BlockState> pStoppingState) {
        return iterateNoiseColumn(pLevel, pRandom, Int1088.fromLong(pX), Int1088.fromLong(pZ), pColumn, pStoppingState);
    }

    private OptionalInt iterateNoiseColumn(LevelHeightAccessor pLevel, RandomState pRandom, Int1088 x, Int1088 z, @Nullable MutableObject<NoiseColumn> pColumn, @Nullable Predicate<BlockState> pStoppingState) {
        NoiseSettings noisesettings = this.settings.value().noiseSettings().clampToHeightAccessor(pLevel);
        int i = noisesettings.getCellHeight();
        int j = noisesettings.minY();
        int k = Mth.intFloorDiv(j, i);
        int l = Mth.intFloorDiv(noisesettings.height(), i);
        if (l <= 0) {
            return OptionalInt.empty();
        } else {
            BlockState[] ablockstate;
            if (pColumn == null) {
                ablockstate = null;
            } else {
                ablockstate = new BlockState[noisesettings.height()];
                pColumn.setValue(new NoiseColumn(j, ablockstate));
            }

            int i1 = noisesettings.getCellWidth();
            int l1 = (int) (x.limb(0) & (i1 - 1));
            int i2 = (int) (z.limb(0) & (i1 - 1));
            double d0 = (double) l1 / (double) i1;
            double d1 = (double) i2 / (double) i1;
            int shift = Integer.numberOfTrailingZeros(i1);
            NoiseChunk noisechunk =
                    new NoiseChunk(
                            1,
                            pRandom,
                            x.shiftRight(shift).shiftLeftSaturated(shift),
                            z.shiftRight(shift).shiftLeftSaturated(shift),
                            noisesettings,
                            DensityFunctions.BeardifierMarker.INSTANCE,
                            this.settings.value(),
                            this.globalFluidPicker,
                            Blender.empty());
            noisechunk.initializeForFirstCellX();
            try {
                noisechunk.advanceCellX(0);

                for (int l2 = l - 1; l2 >= 0; --l2) {
                    noisechunk.selectCellYZ(l2, 0);

                    for (int i3 = i - 1; i3 >= 0; --i3) {
                        int j3 = (k + l2) * i + i3;
                        double d2 = (double) i3 / (double) i;
                        noisechunk.updateForY(j3, d2);
                        noisechunk.updateForLocalX(x, l1, d0);
                        noisechunk.updateForLocalZ(z, i2, d1);
                        BlockState blockstate = noisechunk.getInterpolatedState();
                        BlockState blockstate1 = blockstate == null ? this.defaultBlock : blockstate;
                        if (ablockstate != null) {
                            ablockstate[l2 * i + i3] = blockstate1;
                        }

                        if (pStoppingState != null && pStoppingState.test(blockstate1)) return OptionalInt.of(j3 + 1);
                    }
                }
                return OptionalInt.empty();
            } finally {
                noisechunk.stopInterpolation();
            }
        }
    }

    public void buildSurface(WorldGenRegion pLevel, StructureManager pStructureManager, RandomState pRandom, ChunkAccess pChunk) {
        if (!SharedConstants.debugVoidTerrain(pChunk.getPos())) {
            WorldGenerationContext worldgenerationcontext = new WorldGenerationContext(this, pLevel);
            this.buildSurface(pChunk, worldgenerationcontext, pRandom, pStructureManager, pLevel.getBiomeManager(), pLevel.registryAccess().registryOrThrow(Registry.BIOME_REGISTRY), Blender.of(pLevel));
        }
    }

    @VisibleForTesting
    public void buildSurface(ChunkAccess pChunk, WorldGenerationContext pContext, RandomState pRandom, StructureManager pStructureManager, BiomeManager pBiomeManager, Registry<Biome> pBiomes, Blender pBlender) {
        NoiseChunk noisechunk =
                pChunk.getOrCreateNoiseChunk(p_224321_ -> {
                    return this.createNoiseChunk(p_224321_, pStructureManager, pBlender, pRandom);
                });
        NoiseGeneratorSettings noisegeneratorsettings = this.settings.value();
        pRandom.surfaceSystem().buildSurface(pRandom, pBiomeManager, pBiomes, noisegeneratorsettings.useLegacyRandomSource(), pContext, pChunk, noisechunk);
    }

    public void applyCarvers(WorldGenRegion pLevel, long pSeed, RandomState pRandom, BiomeManager pBiomeManager, StructureManager pStructureManager, ChunkAccess pChunk, GenerationStep.Carving pStep) {
        BiomeManager biomemanager =
                pBiomeManager.withDifferentSource(
                        new BiomeManager.NoiseBiomeSource() {
                            public Holder<Biome> getNoiseBiome(long x, int y, long z) {
                                return NoiseBasedChunkGenerator.this.biomeSource.getNoiseBiome(x, y, z, pRandom.sampler());
                            }

                            public Holder<Biome> getNoiseBiome(Int1088 x, int y, Int1088 z) {
                                return NoiseBasedChunkGenerator.this.biomeSource.getNoiseBiome(x, y, z, pRandom.sampler());
                            }
                        });
        WorldgenRandom worldgenrandom = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        ChunkPos chunkpos = pChunk.getPos();
        NoiseChunk noisechunk =
                pChunk.getOrCreateNoiseChunk(p_224250_ -> {
                    return this.createNoiseChunk(p_224250_, pStructureManager, Blender.of(pLevel), pRandom);
                });
        Aquifer aquifer = noisechunk.aquifer();
        CarvingContext carvingcontext = new CarvingContext(this, pLevel.registryAccess(), pChunk.getHeightAccessorForGeneration(), noisechunk, pRandom);
        CarvingMask carvingmask = ((ProtoChunk) pChunk).getOrCreateCarvingMask(pStep);
        Function<BlockPos, Holder<Biome>> biomeGetter = biomemanager::getBiome;
        Int1088[] zs = new Int1088[17];
        for (int dz = -8; dz <= 8; ++dz) zs[dz + 8] = WorldBounds.addChunkOffset(chunkpos.z(), dz);

        for (int j = -8; j <= 8; ++j) {
            Int1088 x = WorldBounds.addChunkOffset(chunkpos.x(), j);
            for (int k = -8; k <= 8; ++k) {
                Int1088 z = zs[k + 8];
                ChunkAccess chunkaccess = pLevel.getChunk(x, z);
                BiomeGenerationSettings biomegenerationsettings =
                        chunkaccess.carverBiome(() -> {
                            return this.getBiomeGenerationSettings(this.biomeSource.getNoiseBiome(WorldBounds.chunkToBlock(x).shiftRight(2), 0, WorldBounds.chunkToBlock(z).shiftRight(2), pRandom.sampler()));
                        });
                var schedule = biomegenerationsettings.carverSchedule(pStep);
                ChunkPos source = null;
                for (int l = 0, size = schedule.size(); l < size; ++l) {
                    ConfiguredWorldCarver<?> configuredworldcarver = schedule.get(l).value();
                    worldgenrandom.setLargeFeatureSeed(pSeed + (long) l, x, z);
                    if (configuredworldcarver.isStartChunk(worldgenrandom)) {
                        if (source == null) source = new ChunkPos(x, z);
                        configuredworldcarver.carve(carvingcontext, pChunk, biomeGetter, worldgenrandom, aquifer, source, carvingmask);
                    }
                }
            }
        }
    }

    public CompletableFuture<ChunkAccess> fillFromNoise(Executor pExecutor, Blender pBlender, RandomState pRandom, StructureManager pStructureManager, ChunkAccess pChunk) {
        NoiseSettings noisesettings = this.settings.value().noiseSettings().clampToHeightAccessor(pChunk.getHeightAccessorForGeneration());
        int i = noisesettings.minY();
        int j = Mth.intFloorDiv(i, noisesettings.getCellHeight());
        int k = Mth.intFloorDiv(noisesettings.height(), noisesettings.getCellHeight());
        if (k <= 0) {
            return CompletableFuture.completedFuture(pChunk);
        } else {
            int l = pChunk.getSectionIndex(k * noisesettings.getCellHeight() - 1 + i);
            int i1 = pChunk.getSectionIndex(i);
            Set<LevelChunkSection> locked = Sets.newHashSet();
            for (int j1 = l; j1 >= i1; --j1) {
                LevelChunkSection section = pChunk.getSection(j1);
                if (locked.add(section)) section.acquire();
            }

            return CompletableFuture.supplyAsync(
                            Util.wrapThreadWithTaskName(
                                    "wgen_fill_noise",
                                    () -> {
                                        return this.doFill(pBlender, pStructureManager, pRandom, pChunk, j, k);
                                    }),
                            GenerationContext.capture(Util.backgroundExecutor()))
                    .whenCompleteAsync(
                            (p_224309_, p_224310_) -> {
                                for (LevelChunkSection section : locked) {
                                    section.release();
                                }
                            },
                            pExecutor);
        }
    }

    private ChunkAccess doFill(Blender pBlender, StructureManager pStructureManager, RandomState pRandom, ChunkAccess pChunk, int pMinCellY, int pCellCountY) {
        NoiseChunk noise = pChunk.getOrCreateNoiseChunk(c -> this.createNoiseChunk(c, pStructureManager, pBlender, pRandom));
        boolean newFloor = !pChunk.hasPrimedHeightmap(Heightmap.Types.OCEAN_FLOOR_WG);
        boolean newSurface = !pChunk.hasPrimedHeightmap(Heightmap.Types.WORLD_SURFACE_WG);
        Heightmap floor = pChunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = pChunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        ChunkPos pos = pChunk.getPos();
        Int1088 originX = pos.getMinBlockX();
        Int1088 originZ = pos.getMinBlockZ();
        boolean voidTerrain = SharedConstants.debugVoidTerrain(pos);
        ProtoChunk proto = pChunk.getClass() == ProtoChunk.class ? (ProtoChunk) pChunk : null;
        Aquifer aquifer = noise.aquifer();
        BlockPos.MutableBlockPos fluidPos = new BlockPos.MutableBlockPos();
        int width = noise.cellWidth();
        int height = noise.cellHeight();
        int columns = 16 / width;
        boolean bulkStone = this.defaultBlock.getMaterial().blocksMotion() && !this.defaultBlock.isAir()
                && this.defaultBlock.getLightEmission() == 0 && this.defaultBlock.getFluidState().isEmpty();
        // Defer disjoint, proven-stone cells until all X slices have been visited.
        // A full mask can then replace the section without allocating bit storage.
        long[] stoneCells = bulkStone && 16 % width == 0 && 16 % height == 0
                ? new long[pChunk.getSections().length] : null;
        boolean trackFloor = proto != null && newFloor && width <= 8;
        boolean trackSurface = proto != null && newSurface && width <= 8;
        // Absolute values are API boundaries; reuse the chunk's 16 columns at every Y.
        Int1088[] blockX = new Int1088[16];
        Int1088[] blockZ = new Int1088[16];
        for (int offset = 0; offset < 16; ++offset) {
            blockX[offset] = WorldBounds.addBlockOffset(originX, offset);
            blockZ[offset] = WorldBounds.addBlockOffset(originZ, offset);
        }

        noise.initializeForFirstCellX();
        try {
            for (int cellX = 0; cellX < columns; ++cellX) {
                noise.advanceCellX(cellX);
                for (int cellZ = 0; cellZ < columns; ++cellZ) {
                    // Each cell column is filled top-down. For new heightmaps,
                    // only the first matching block of each local column matters.
                    long floorFound = 0, surfaceFound = 0;
                    int sectionIndex = -1;
                    LevelChunkSection section = null;
                    for (int cellY = pCellCountY - 1; cellY >= 0; --cellY) {
                        noise.selectCellYZ(cellY, cellZ);
                        int terrainCellKind = noise.terrainCellKind();
                        if (terrainCellKind == TerrainSlices.CELL_AIR || terrainCellKind == TerrainSlices.CELL_STONE && voidTerrain) continue;
                        if (terrainCellKind == TerrainSlices.CELL_STONE && bulkStone) {
                            int cellBottom = (pMinCellY + cellY) * height;
                            int remaining = height;
                            while (remaining > 0) {
                                int y = cellBottom + height - remaining;
                                int localY = y & 15;
                                int filledHeight = Math.min(remaining, 16 - localY);
                                int filledSectionIndex = pChunk.getSectionIndex(y);
                                if (stoneCells != null && localY % height == 0 && filledHeight == height) {
                                    stoneCells[filledSectionIndex] |= 1L << ((localY / height * columns + cellX) * columns + cellZ);
                                } else {
                                    pChunk.getSection(filledSectionIndex).fillBoxUnchecked(cellX * width, localY, cellZ * width, width, filledHeight, width, this.defaultBlock);
                                }
                                remaining -= filledHeight;
                            }
                            int topY = cellBottom + height - 1;
                            for (int dx = 0; dx < width; ++dx) {
                                int localX = cellX * width + dx;
                                for (int dz = 0; dz < width; ++dz) {
                                    int localZ = cellZ * width + dz;
                                    long columnBit = 1L << (dx * width + dz);
                                    if (!trackFloor || (floorFound & columnBit) == 0) {
                                        floor.update(localX, topY, localZ, this.defaultBlock);
                                        floorFound |= columnBit;
                                    }
                                    if (!trackSurface || (surfaceFound & columnBit) == 0) {
                                        surface.update(localX, topY, localZ, this.defaultBlock);
                                        surfaceFound |= columnBit;
                                    }
                                }
                            }
                            continue;
                        }
                        for (int dy = height - 1; dy >= 0; --dy) {
                            int y = (pMinCellY + cellY) * height + dy;
                            int index = pChunk.getSectionIndex(y);
                            if (index != sectionIndex) {
                                sectionIndex = index;
                                section = pChunk.getSection(index);
                            }
                            int localY = y & 15;
                            noise.updateForY(y, (double) dy / height);
                            for (int dx = 0; dx < width; ++dx) {
                                Int1088 x = blockX[cellX * width + dx];
                                int localX = cellX * width + dx;
                                noise.updateForLocalX(x, dx, (double) dx / width);
                                for (int dz = 0; dz < width; ++dz) {
                                    Int1088 z = blockZ[cellZ * width + dz];
                                    int localZ = cellZ * width + dz;
                                    noise.updateForLocalZ(z, dz, (double) dz / width);
                                    BlockState state = noise.sampleBlock(aquifer);
                                    if (state == null) state = this.defaultBlock;
                                    if (state == AIR || voidTerrain) continue;
                                    if (state.getLightEmission() != 0) {
                                        if (proto != null) {
                                            proto.addLight(ProtoChunk.packOffsetCoordinates(localX, localY, localZ), sectionIndex);
                                        } else if (pChunk instanceof ProtoChunk other) {
                                            other.addLight(new BlockPos(x, y, z));
                                        }
                                    }
                                    section.setBlockState(localX, localY, localZ, state, false);
                                    long columnBit = 1L << (dx * width + dz);
                                    if (!trackFloor || ((floorFound & columnBit) == 0 && state.getMaterial().blocksMotion())) {
                                        floor.update(localX, y, localZ, state);
                                        floorFound |= columnBit;
                                    }
                                    if (!trackSurface || ((surfaceFound & columnBit) == 0 && !state.isAir())) {
                                        surface.update(localX, y, localZ, state);
                                        surfaceFound |= columnBit;
                                    }
                                    if (aquifer.shouldScheduleFluidUpdate() && !state.getFluidState().isEmpty()) {
                                        if (proto != null) {
                                            proto.addPackedPostProcess(ProtoChunk.packOffsetCoordinates(localX, localY, localZ), sectionIndex);
                                        } else {
                                            pChunk.markPosForPostprocessing(fluidPos.set(x, y, z));
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                noise.swapSlices();
            }
            if (stoneCells != null) this.fillStoneSections(pChunk, stoneCells, width, height, columns);
        } finally {
            noise.stopInterpolation();
        }
        return pChunk;
    }

    private void fillStoneSections(ChunkAccess chunk, long[] stoneCells, int width, int height, int columns) {
        int cellsPerLayer = columns * columns;
        long layerMask = (1L << cellsPerLayer) - 1;
        long sectionMask = -1L >>> (64 - cellsPerLayer * (16 / height));
        for (int sectionIndex = 0; sectionIndex < stoneCells.length; ++sectionIndex) {
            long cells = stoneCells[sectionIndex];
            if (cells == 0) continue;
            LevelChunkSection section = chunk.getSection(sectionIndex);
            if (cells == sectionMask) {
                section.fillUnchecked(this.defaultBlock);
                continue;
            }
            for (int y = 0; y < 16; y += height, cells >>>= cellsPerLayer) {
                long layer = cells & layerMask;
                if (layer == layerMask) {
                    // A uniform half/slab must not overwrite the rest of the section.
                    section.fillBoxUnchecked(0, y, 0, 16, height, 16, this.defaultBlock);
                } else {
                    while (layer != 0) {
                        int cell = Long.numberOfTrailingZeros(layer);
                        section.fillBoxUnchecked(cell / columns * width, y, cell % columns * width, width, height, width, this.defaultBlock);
                        layer &= layer - 1;
                    }
                }
            }
        }
    }

    public int getGenDepth() {
        return this.settings.value().noiseSettings().height();
    }

    public int getSeaLevel() {
        return this.settings.value().seaLevel();
    }

    public int getMinY() {
        return this.settings.value().noiseSettings().minY();
    }

    public void spawnOriginalMobs(WorldGenRegion pLevel) {
        if (!this.settings.value().disableMobGeneration()) {
            ChunkPos chunkpos = pLevel.getCenter();
            Holder<Biome> holder = pLevel.getBiome(chunkpos.getWorldPosition().atY(pLevel.getMaxBuildHeight() - 1));
            WorldgenRandom worldgenrandom = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
            worldgenrandom.setDecorationSeed(pLevel.getSeed(), chunkpos.getMinBlockX(), chunkpos.getMinBlockZ());
            NaturalSpawner.spawnMobsForChunkGeneration(pLevel, holder, chunkpos, worldgenrandom);
        }
    }
}
