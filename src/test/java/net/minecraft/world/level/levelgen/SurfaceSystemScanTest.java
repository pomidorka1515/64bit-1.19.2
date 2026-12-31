package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.data.worldgen.SurfaceRuleData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BlockColumn;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
import net.minecraft.world.level.levelgen.synth.CoordinatePrecision;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.GeneratorMode;
import net.minecraft.world.ticks.ProtoChunkTicks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SurfaceSystemScanTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void cachedSectionsAndNullBandMatchTheOriginalScan() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        var system = system(state, settings, 3);
        for (var biome : List.of(Biomes.PLAINS, Biomes.DESERT, Biomes.BADLANDS, Biomes.ERODED_BADLANDS,
                Biomes.FROZEN_OCEAN, Biomes.DEEP_FROZEN_OCEAN, Biomes.SWAMP, Biomes.STONY_PEAKS)) {
            for (int preliminary : new int[] {-80, 8, 13, 70, 110, 400}) {
                compare(system, state, settings, new ChunkPos(-3, 2), biome, preliminary, false, true);
            }
        }
    }

    @Test
    void skipsBlockReadsRatherThanOnlyRuleEvaluation() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        var chunks = compare(system(state, settings, 3), state, settings, new ChunkPos(0, 0), Biomes.PLAINS, 70, false, false);
        var actual = chunks[0];
        var expected = chunks[1];
        assertEquals(0, actual.blockReads, "surface reads should use the cached section");
        for (int y = 8; y < 63; ++y) {
            assertEquals(0, actual.reads[y + 64], "unexpected read inside null band at Y=" + y);
            assertTrue(expected.reads[y + 64] > 0);
        }
        assertTrue(actual.totalReads < expected.totalReads * 0.5,
                "section reads: " + actual.totalReads + " vs " + expected.totalReads);
    }

    @Test
    void customRulesAndOtherDimensionsRetainTheFullScan() throws Exception {
        for (var preset : List.of(NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END, NoiseGeneratorSettings.CAVES)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
            compare(system(state, settings, 3), state, settings, new ChunkPos(1, -1), Biomes.PLAINS, 70, false, true);
        }
        var base = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        for (var rules : List.of(
                SurfaceRules.state(Blocks.GLOWSTONE.defaultBlockState()),
                SurfaceRules.sequence(base.surfaceRule(), SurfaceRules.state(Blocks.GLOWSTONE.defaultBlockState())),
                SurfaceRuleData.overworldLike(false, false, true),
                SurfaceRuleData.overworldLike(true, true, true))) {
            var settings = settings(base, rules);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
            compare(system(state, settings, 3), state, settings, new ChunkPos(0, 0), Biomes.DESERT, 70, false, true);
        }
    }

    @Test
    void boundedLookaheadPreservesCeilingPredicatesAtTheSkipBoundary() throws Exception {
        var base = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        for (var condition : List.of(SurfaceRules.ON_CEILING, SurfaceRules.not(SurfaceRules.ON_CEILING), SurfaceRules.UNDER_CEILING,
                SurfaceRules.stoneDepthCheck(4, false, CaveSurface.CEILING), SurfaceRules.stoneDepthCheck(0, false, 6, CaveSurface.CEILING))) {
            var rules = SurfaceRules.ifTrue(SurfaceRules.abovePreliminarySurface(),
                    SurfaceRules.ifTrue(condition, SurfaceRules.state(Blocks.SANDSTONE.defaultBlockState())));
            var settings = settings(base, rules);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
            for (int preliminary : new int[] {63, 66, 70}) {
                compare(system(state, settings, 3), state, settings, new ChunkPos(0, 0), Biomes.DESERT, preliminary, false, true);
            }
        }
    }

    @Test
    void exactCoordinatesModesAndLegacyBiomeHeightStayUnchanged() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, -1);
        for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
            try (var ignored = GenerationContext.open(new GeneratorConfig(mode, precision))) {
                for (var origin : List.of(Int1088.fromLong(Long.MAX_VALUE).shiftRight(4),
                        Int1088.ONE.shiftLeftSaturated(156), Int1088.ONE.shiftLeftSaturated(1020),
                        Int1088.MIN.shiftRight(4), Int1088.MAX.shiftRight(4))) {
                    // Include extreme surface depths: they retain their intentional
                    // overflow outside the patched generator policy.
                    int depth = mode.uses32BitArithmetic() ? Integer.MAX_VALUE : 3;
                    compare(system(state, settings, depth), state, settings, new ChunkPos(origin, origin),
                            Biomes.DESERT, 70, precision == CoordinatePrecision.LOSSY, true);
                }
            }
        }
    }

    @Test
    void generatedTerrainAndThreeDimensionalBiomesMatch() throws Exception {
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 1234);
            var source = MultiNoiseBiomeSource.Preset.OVERWORLD.biomeSource(BuiltinRegistries.BIOME);
            var generator = new NoiseBasedChunkGenerator(BuiltinRegistries.STRUCTURE_SETS, BuiltinRegistries.NOISE, source, Holder.direct(settings));
            var biomes = new BiomeManager((x, y, z) -> source.getNoiseBiome(x, y, z, state.sampler()), 1234);
            var height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
            var context = new WorldGenerationContext(generator, height);
            var lava = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
            var water = new Aquifer.FluidStatus(settings.seaLevel(), settings.defaultFluid());
            Aquifer.FluidPicker fluids = (x, y, z) -> y < -54 ? lava : water;
            for (var origin : List.of(Int1088.fromLong(-3), Int1088.ONE.shiftLeftSaturated(156), Int1088.ONE.shiftLeftSaturated(1020))) {
                var pos = new ChunkPos(origin, origin);
                var actual = new CountingChunk(pos, height);
                var expected = new CountingChunk(pos, height);
                for (var chunk : List.of(actual, expected)) {
                    chunk.getOrCreateNoiseChunk(c -> NoiseChunk.forChunk(c, state, DensityFunctions.BeardifierMarker.INSTANCE, settings, fluids, Blender.empty()));
                    generator.fillFromNoise(Runnable::run, Blender.empty(), state, null, chunk).join();
                }
                var system = state.surfaceSystem();
                reference(system, state, biomes, settings.useLegacyRandomSource(), context, expected,
                        expected.getOrCreateNoiseChunk(c -> { throw new AssertionError(); }), settings.defaultBlock());
                system.buildSurface(state, biomes, BuiltinRegistries.BIOME, settings.useLegacyRandomSource(), context, actual,
                        actual.getOrCreateNoiseChunk(c -> { throw new AssertionError(); }));
                assertChunks(expected, actual, preset.location() + " " + origin);
            }
        }
    }

    private static SurfaceSystem system(RandomState state, NoiseGeneratorSettings settings, int depth) {
        return new SurfaceSystem(state, settings.defaultBlock(), settings.seaLevel(), state.aquiferRandom()) {
            @Override
            protected int getSurfaceDepth(Int1088 x, Int1088 z) { return depth; }
        };
    }

    private static NoiseGeneratorSettings settings(NoiseGeneratorSettings base, SurfaceRules.RuleSource rules) {
        return new NoiseGeneratorSettings(base.noiseSettings(), base.defaultBlock(), base.defaultFluid(), base.noiseRouter(), rules,
                base.spawnTarget(), base.seaLevel(), base.disableMobGeneration(), base.aquifersEnabled(), base.oreVeinsEnabled(), base.useLegacyRandomSource());
    }

    private static CountingChunk[] compare(SurfaceSystem system, RandomState state, NoiseGeneratorSettings settings, ChunkPos pos,
            ResourceKey<Biome> biome, int preliminary, boolean legacy, boolean mixed) throws Exception {
        var height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        var actual = new CountingChunk(pos, height);
        var expected = new CountingChunk(pos, height);
        for (var chunk : List.of(actual, expected)) {
            for (int y = height.getMinBuildHeight(); y <= Math.min(96, height.getMaxBuildHeight() - 1); ++y) {
                for (int x = 0; x < 16; ++x) for (int z = 0; z < 16; ++z) {
                    BlockState block = settings.defaultBlock();
                    if (mixed) {
                        int floor = 60 + x % 6;
                        if (y == floor || (x % 3 == 0 && y > floor - 3 && y < floor + 4)
                                || (x % 5 == 0 && y >= 1 && y <= 12)) block = Blocks.AIR.defaultBlockState();
                        if (z % 4 == 0 && y > 84 && y < 91) block = Blocks.WATER.defaultBlockState();
                        if (z % 7 == 0 && y == 75) block = Blocks.GRANITE.defaultBlockState();
                    }
                    chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, block);
                }
            }
            Heightmap.primeHeightmaps(chunk, Set.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
            chunk.count = true;
        }
        var holder = BuiltinRegistries.BIOME.getHolderOrThrow(biome);
        var biomes = new BiomeManager((x, y, z) -> holder, 1234);
        var generator = new NoiseBasedChunkGenerator(BuiltinRegistries.STRUCTURE_SETS, BuiltinRegistries.NOISE,
                new FixedBiomeSource(holder), Holder.direct(settings));
        var context = new WorldGenerationContext(generator, height);
        var noise = new NoiseChunk(4, state, pos.getMinBlockX(), pos.getMinBlockZ(), settings.noiseSettings(),
                DensityFunctions.BeardifierMarker.INSTANCE, settings,
                (x, y, z) -> new Aquifer.FluidStatus(settings.seaLevel(), settings.defaultFluid()), Blender.empty()) {
            @Override
            public int preliminarySurfaceLevel(Int1088 x, Int1088 z) { return preliminary; }
        };
        reference(system, state, biomes, legacy, context, expected, noise, settings.defaultBlock());
        system.buildSurface(state, biomes, BuiltinRegistries.BIOME, legacy, context, actual, noise);
        actual.count = expected.count = false;
        assertChunks(expected, actual, biome.location() + " preliminary=" + preliminary);
        return new CountingChunk[] {actual, expected};
    }

    private static void assertChunks(CountingChunk expected, CountingChunk actual, String message) {
        for (int section = 0; section < actual.getSectionsCount(); ++section) {
            for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
                assertSame(expected.getSection(section).getBlockState(x, y, z), actual.getSection(section).getBlockState(x, y, z),
                        "surface mismatch: " + message + " section=" + section + " local=" + x + "," + y + "," + z);
            }
        }
        for (var type : List.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG)) {
            assertArrayEquals(expected.getOrCreateHeightmapUnprimed(type).getRawData(), actual.getOrCreateHeightmapUnprimed(type).getRawData());
        }
        assertArrayEquals(expected.getPostProcessing(), actual.getPostProcessing());
        assertArrayEquals(expected.getPackedLights(), actual.getPackedLights());
    }

    /** Original per-block traversal, including exact stone-depth lookahead. */
    private static void reference(SurfaceSystem system, RandomState state, BiomeManager biomes, boolean legacy,
            WorldGenerationContext generation, ChunkAccess chunk, NoiseChunk noise, BlockState defaultBlock) throws Exception {
        var pos = new BlockPos.MutableBlockPos();
        var biomePos = new BlockPos.MutableBlockPos();
        var height = chunk.getHeightAccessorForGeneration();
        int minY = height.getMinBuildHeight();
        int maxY = height.getMaxBuildHeight();
        BlockColumn column = new BlockColumn() {
            public BlockState getBlock(int y) { return chunk.getBlockState(pos.setY(y)); }
            public void setBlock(int y, BlockState block) {
                if (y >= minY && y < maxY) {
                    chunk.setBlockState(pos.setY(y), block, false);
                    if (!block.getFluidState().isEmpty()) chunk.markPosForPostprocessing(pos);
                }
            }
        };
        var context = new SurfaceRules.Context(system, state, chunk, noise, biomes::getBiome, BuiltinRegistries.BIOME, generation);
        var rule = state.surface.bind(context);
        Method badlands = SurfaceSystem.class.getDeclaredMethod("erodedBadlandsExtension", BlockColumn.class, Int1088.class, Int1088.class, int.class, LevelHeightAccessor.class);
        Method frozen = SurfaceSystem.class.getDeclaredMethod("frozenOceanExtension", int.class, Biome.class, BlockColumn.class,
                BlockPos.MutableBlockPos.class, Int1088.class, Int1088.class, int.class, LevelHeightAccessor.class);
        badlands.setAccessible(true);
        frozen.setAccessible(true);
        for (int x = 0; x < 16; ++x) for (int z = 0; z < 16; ++z) {
            Int1088 bx = chunk.getPos().getBlockX(x), bz = chunk.getPos().getBlockZ(z);
            int start = WorldBounds.clampBuildHeight(WorldBounds.addSaturated(chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z), 1), minY, maxY);
            pos.setX(bx).setZ(bz);
            var biome = biomes.getBiome(biomePos.set(bx, legacy ? 0 : start, bz));
            if (biome.is(Biomes.ERODED_BADLANDS)) badlands.invoke(system, column, bx, bz, start, chunk);
            context.updateXZ(bx, bz);
            int above = 0, water = Integer.MIN_VALUE, bottom = Integer.MAX_VALUE;
            for (int y = start; y >= minY; --y) {
                var block = column.getBlock(y);
                if (block.isAir()) {
                    above = 0;
                    water = Integer.MIN_VALUE;
                } else if (!block.getFluidState().isEmpty()) {
                    if (water == Integer.MIN_VALUE) water = y + 1;
                } else {
                    if (bottom >= y) {
                        bottom = minY;
                        for (int below = y - 1; below >= minY; --below) {
                            var next = column.getBlock(below);
                            if (next.isAir() || !next.getFluidState().isEmpty()) {
                                bottom = WorldBounds.addSaturated(below, 1);
                                break;
                            }
                            if (below == minY) break;
                        }
                    }
                    ++above;
                    if (block == defaultBlock) {
                        context.updateY(above, Math.max(0, y - bottom + 1), water, bx, y, bz);
                        var result = rule.sample();
                        if (result != null) column.setBlock(y, result);
                    }
                }
                if (y == minY) break;
            }
            if (biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) {
                frozen.invoke(system, context.getMinSurfaceLevel(), biome.value(), column, biomePos, bx, bz, start, height);
            }
        }
    }

    private static final class CountingChunk extends ProtoChunk {
        final int[] reads;
        int totalReads;
        int blockReads;
        boolean count;

        CountingChunk(ChunkPos pos, LevelHeightAccessor height) {
            super(pos, UpgradeData.EMPTY, sections(height), new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), height, BuiltinRegistries.BIOME, null);
            reads = new int[height.getHeight()];
            for (var section : getSections()) ((CountingSection) section).chunk = this;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (count) ++blockReads;
            return super.getBlockState(pos);
        }

        private static LevelChunkSection[] sections(LevelHeightAccessor height) {
            var sections = new LevelChunkSection[height.getSectionsCount()];
            for (int i = 0; i < sections.length; ++i) sections[i] = new CountingSection(height.getSectionYFromSectionIndex(i));
            return sections;
        }
    }

    private static final class CountingSection extends LevelChunkSection {
        CountingChunk chunk;

        CountingSection(int sectionY) { super(sectionY, BuiltinRegistries.BIOME); }

        @Override
        public BlockState getBlockState(int x, int y, int z) {
            if (chunk != null && chunk.count) {
                ++chunk.totalReads;
                ++chunk.reads[bottomBlockY() + y - chunk.getMinBuildHeight()];
            }
            return super.getBlockState(x, y, z);
        }
    }
}
