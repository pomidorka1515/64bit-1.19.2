package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainStoneFillTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void fullStoneSectionsUseZeroBitsWithoutSamplingBlocks() {
        var base = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.NETHER);
        var state = RandomState.create(base, BuiltinRegistries.NOISE, 42);
        for (int horizontal : new int[] {1, 2, 4}) for (int vertical : new int[] {1, 2, 4}) {
            var layout = NoiseSettings.create(-32, 64, horizontal, vertical);
            var settings = settings(base, layout);
            var chunk = chunk(layout);
            var noise = new SyntheticNoiseChunk(state, settings, false, 0);
            chunk.getOrCreateNoiseChunk(c -> noise);
            generator(settings).fillFromNoise(Runnable::run, Blender.empty(), state, null, chunk).join();
            assertEquals(0, noise.samples);
            for (var section : chunk.getSections()) {
                assertEquals(0, paletteBits(section));
                assertFalse(section.hasOnlyAir());
                assertFalse(section.isRandomlyTicking());
                for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
                    assertSame(Blocks.STONE.defaultBlockState(), section.getBlockState(x, y, z));
                }
            }
        }
    }

    @Test
    void deferredStoneMatchesPerBlockOutputForHalfSectionsMixedCellsAndSplitCells() throws Exception {
        var base = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.NETHER);
        var state = RandomState.create(base, BuiltinRegistries.NOISE, 42);
        for (int horizontal : new int[] {1, 2, 3, 4}) for (int vertical : new int[] {1, 2, 3, 4}) {
            var layout = vertical == 3 ? NoiseSettings.create(-48, 96, horizontal, vertical)
                    : NoiseSettings.create(-32, 64, horizontal, vertical);
            var settings = settings(base, layout);
            for (int pattern : new int[] {1, 2}) for (boolean primed : new boolean[] {false, true}) {
                var actual = chunk(layout);
                var expected = chunk(layout);
                var optimized = new SyntheticNoiseChunk(state, settings, false, pattern);
                var reference = new SyntheticNoiseChunk(state, settings, true, pattern);
                actual.getOrCreateNoiseChunk(c -> optimized);
                expected.getOrCreateNoiseChunk(c -> reference);
                for (var chunk : List.of(actual, expected)) {
                    // Include old states both inside and outside the generated cells.
                    chunk.getSection(0).setBlockState(0, 0, 0, Blocks.LAVA.defaultBlockState());
                    chunk.getSection(1).setBlockState(15, 15, 15, Blocks.OAK_LEAVES.defaultBlockState());
                    if (primed) {
                        for (var type : List.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG)) {
                            chunk.getOrCreateHeightmapUnprimed(type).update(0, -32, 0, Blocks.STONE.defaultBlockState());
                        }
                    }
                }
                var generator = generator(settings);
                generator.fillFromNoise(Runnable::run, Blender.empty(), state, null, expected).join();
                generator.fillFromNoise(Runnable::run, Blender.empty(), state, null, actual).join();
                assertTrue(optimized.samples < reference.samples);
                for (int index = 0; index < actual.getSections().length; ++index) {
                    var a = actual.getSection(index);
                    var e = expected.getSection(index);
                    for (String name : List.of("nonEmptyBlockCount", "tickingBlockCount", "tickingFluidCount")) {
                        Field field = LevelChunkSection.class.getDeclaredField(name);
                        field.setAccessible(true);
                        assertEquals(field.getShort(e), field.getShort(a), name);
                    }
                    for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
                        assertSame(e.getBlockState(x, y, z), a.getBlockState(x, y, z));
                    }
                }
                for (var type : List.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG)) {
                    assertArrayEquals(expected.getOrCreateHeightmapUnprimed(type).getRawData(), actual.getOrCreateHeightmapUnprimed(type).getRawData());
                }
                assertArrayEquals(expected.getPostProcessing(), actual.getPostProcessing());
                assertArrayEquals(expected.getPackedLights(), actual.getPackedLights());
            }
        }
    }

    private static NoiseGeneratorSettings settings(NoiseGeneratorSettings base, NoiseSettings layout) {
        return new NoiseGeneratorSettings(layout, Blocks.STONE.defaultBlockState(), base.defaultFluid(), base.noiseRouter(),
                base.surfaceRule(), base.spawnTarget(), base.seaLevel(), base.disableMobGeneration(), false, false, base.useLegacyRandomSource());
    }

    private static NoiseBasedChunkGenerator generator(NoiseGeneratorSettings settings) {
        var biomes = new FixedBiomeSource(BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.PLAINS));
        return new NoiseBasedChunkGenerator(BuiltinRegistries.STRUCTURE_SETS, BuiltinRegistries.NOISE, biomes, Holder.direct(settings));
    }

    private static ProtoChunk chunk(NoiseSettings layout) {
        return new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(layout.minY(), layout.height()), BuiltinRegistries.BIOME, null);
    }

    private static int paletteBits(LevelChunkSection section) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            section.getStates().write(buffer);
            return buffer.readUnsignedByte();
        } finally {
            buffer.release();
        }
    }

    /** Drives the real fill loop with deterministic, disjoint stone and mixed cells. */
    private static final class SyntheticNoiseChunk extends NoiseChunk {
        private final boolean reference;
        private final int pattern;
        private int cellX, cellY, cellZ;
        int samples;

        SyntheticNoiseChunk(RandomState state, NoiseGeneratorSettings settings, boolean reference, int pattern) {
            super(16 / settings.noiseSettings().getCellWidth(), state, 0, 0, settings.noiseSettings(),
                    DensityFunctions.BeardifierMarker.INSTANCE, settings,
                    (x, y, z) -> new Aquifer.FluidStatus(32, Blocks.WATER.defaultBlockState()), Blender.empty());
            this.reference = reference;
            this.pattern = pattern;
        }

        @Override
        public void initializeForFirstCellX() {}
        @Override
        public void advanceCellX(int x) { cellX = x; }
        @Override
        public void selectCellYZ(int y, int z) {
            cellY = y;
            cellZ = z;
            cellStartBlockY = (cellNoiseMinY + y) * cellHeight;
        }
        @Override
        public void swapSlices() {}
        @Override
        public void stopInterpolation() {}

        private boolean stone() {
            return pattern == 0 || (pattern == 1 ? (cellStartBlockY & 15) < 8 : (cellX + cellY + cellZ) % 3 != 0);
        }

        @Override
        int terrainCellKind() { return !reference && stone() ? TerrainSlices.CELL_STONE : TerrainSlices.CELL_NONE; }

        @Override
        BlockState sampleBlock(Aquifer aquifer) {
            ++samples;
            if (stone()) return null;
            return switch ((int) (inCellX + inCellZ + inCellY) % 5) {
                case 0 -> Blocks.LAVA.defaultBlockState();
                case 1 -> Blocks.WATER.defaultBlockState();
                case 2 -> Blocks.GLOWSTONE.defaultBlockState();
                case 3 -> Blocks.OAK_LEAVES.defaultBlockState();
                default -> Blocks.AIR.defaultBlockState();
            };
        }
    }
}
