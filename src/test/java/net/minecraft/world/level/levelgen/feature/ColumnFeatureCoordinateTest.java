package net.minecraft.world.level.levelgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.feature.configurations.ColumnFeatureConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ColumnFeatureCoordinateTest {
    private static final BlockPos WIDE_ORIGIN = new BlockPos(
            Int1088.ONE.shiftLeftSaturated(1024).addSaturated(-1L), 0, Int1088.ONE.shiftLeftSaturated(192).negate().addSaturated(-1L));

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void basaltColumnsKeepWriteOrderAcrossLimbCarries() {
        var local = basaltWrites(BlockPos.ZERO);
        assertFalse(local.isEmpty());
        assertEquals(local, basaltWrites(WIDE_ORIGIN));
    }

    @Test
    void dripstoneColumnsKeepWriteOrderAcrossLimbCarries() {
        for (boolean pointingUp : new boolean[] {false, true}) {
            var local = dripstoneWrites(BlockPos.ZERO, pointingUp);
            assertFalse(local.isEmpty());
            assertEquals(local, dripstoneWrites(WIDE_ORIGIN, pointingUp));
        }
    }

    private static List<BlockPos> basaltWrites(BlockPos origin) {
        List<BlockPos> writes = new ArrayList<>();
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.NETHER);
        var biomes = new FixedBiomeSource(BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.BASALT_DELTAS));
        var generator = new NoiseBasedChunkGenerator(BuiltinRegistries.STRUCTURE_SETS, BuiltinRegistries.NOISE, biomes, settings);
        var config = new ColumnFeatureConfiguration(ConstantInt.of(3), ConstantInt.of(6));
        assertTrue(Feature.BASALT_COLUMNS.place(new FeaturePlaceContext<>(Optional.empty(), level(origin, writes), generator, RandomSource.create(42), origin.atY(1), config)));
        return writes;
    }

    private static List<BlockPos> dripstoneWrites(BlockPos origin, boolean pointingUp) {
        List<BlockPos> writes = new ArrayList<>();
        var dripstone = new LargeDripstoneFeature.LargeDripstone(origin.atY(15), pointingUp, 6, 1.0, 1.0);
        dripstone.placeBlocks(level(origin, writes), RandomSource.create(42), LargeDripstoneFeature.WindOffsetter.noWind());
        return writes;
    }

    @SuppressWarnings("unchecked")
    private static WorldGenLevel level(BlockPos origin, List<BlockPos> writes) {
        Map<BlockPos, BlockState> placed = new HashMap<>();
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getMinBuildHeight": return -64;
                case "getMaxBuildHeight": return 320;
                case "getHeight": return 22;
            }
            BlockPos pos = (BlockPos) args[0];
            long x = Int1088Math.signedDifferenceAsLong(pos.getX(), origin.getX());
            long z = Int1088Math.signedDifferenceAsLong(pos.getZ(), origin.getZ());
            assertTrue(x >= -16 && x <= 16 && z >= -16 && z <= 16);
            BlockPos local = new BlockPos(x, pos.getY(), z);
            if (method.getName().equals("setBlock")) {
                writes.add(local);
                placed.put(local, (BlockState) args[1]);
                return true;
            }
            // Irregular terrain exercises both upward and downward basalt searches.
            int floor = (int) ((x ^ z) & 3L);
            BlockState state = placed.getOrDefault(local, pos.getY() <= floor ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
            return switch (method.getName()) {
                case "getBlockState" -> state;
                case "isStateAtPosition" -> ((Predicate<BlockState>) args[1]).test(state);
                default -> throw new AssertionError(method);
            };
        });
    }
}
