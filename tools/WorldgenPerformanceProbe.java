package net.minecraft.world.level.levelgen;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.*;

/** In-memory generation benchmark. Never opens a save or changes generator policy. */
public final class WorldgenPerformanceProbe {
    private record Area(String name, Int1088 chunkX, Int1088 chunkZ) {}

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        GeneratorMode mode = args.length > 6 ? Objects.requireNonNull(GeneratorMode.parse(args[6]), "Unknown generator mode") : GeneratorMode.BIT_64_STABLE_SHIFTS;
        CoordinatePrecision precision = args.length > 7 ? Objects.requireNonNull(CoordinatePrecision.parse(args[7]), "Unknown coordinate precision") : CoordinatePrecision.PRECISE;
        long seed = args.length > 5 ? Long.parseLong(args[5]) : 0L;
        try (var context = GenerationContext.open(new GeneratorConfig(mode, precision))) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
            var state = RandomState.create(settings.value(), BuiltinRegistries.NOISE, seed);
            var biomes = MultiNoiseBiomeSource.Preset.OVERWORLD.biomeSource(BuiltinRegistries.BIOME);
            var generator = new NoiseBasedChunkGenerator(BuiltinRegistries.STRUCTURE_SETS, BuiltinRegistries.NOISE, biomes, settings);
            var lava = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
            var water = new Aquifer.FluidStatus(settings.value().seaLevel(), settings.value().defaultFluid());
            Aquifer.FluidPicker fluids = (x, y, z) -> y < -54 ? lava : water;
            int repetitions = args.length == 0 ? 8 : Integer.parseInt(args[0]);
            // An optional longer warmup separates steady-state work from JIT startup.
            int warmup = args.length > 2 ? Integer.parseInt(args[2]) : 3;
            Area[] areas = args.length > 3 ? new Area[] {
                    new Area("origin", Int1088.fromLong(8), Int1088.ZERO),
                    new Area("selected", Int1088.parseDecimal(args[3]).shiftRight(4), args.length > 4 ? Int1088.parseDecimal(args[4]).shiftRight(4) : Int1088.ZERO)
            } : new Area[] {
                    new Area("origin", Int1088.fromLong(8), Int1088.ZERO),
                    new Area("160-bit", Int1088.fromLong(8), Int1088.ONE.shiftLeftSaturated(156)),
                    new Area("1024-bit", Int1088.fromLong(8), Int1088.ONE.shiftLeftSaturated(1020))
            };
            for (int i = 0; i < warmup; ++i)
                for (Area area : areas) generate(generator, state, fluids, area, i);
            try (var recording = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"))) {
                recording.start();
                var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
                for (Area area : areas) {
                    long bytes = allocatedBytes(memory);
                    long cpu = cpuTime(memory);
                    long start = System.nanoTime();
                    long checksum = 0;
                    for (int i = 0; i < repetitions; ++i) checksum += generate(generator, state, fluids, area, warmup + i);
                    System.out.printf(
                            "%s chunks=%d ms/chunk=%.3f cpu-ms/chunk=%.3f MB/chunk=%.3f checksum=%d%n",
                            area.name(), repetitions, (System.nanoTime() - start) / 1e6 / repetitions, (cpuTime(memory) - cpu) / 1e6 / repetitions, (allocatedBytes(memory) - bytes) / 1e6 / repetitions, checksum);
                }
                recording.stop();
                if (args.length > 1)
                    recording.dump(Path.of(args[1]));
            }
        }
    }

    private static long allocatedBytes(ThreadMXBean memory) {
        long total = 0;
        for (long bytes : memory.getThreadAllocatedBytes(memory.getAllThreadIds()))
            if (bytes > 0)
                total += bytes;
        return total;
    }

    private static long cpuTime(ThreadMXBean memory) {
        long total = 0;
        for (long thread : memory.getAllThreadIds()) {
            long cpu = memory.getThreadCpuTime(thread);
            if (cpu > 0)
                total += cpu;
        }
        return total;
    }

    private static long generate(NoiseBasedChunkGenerator generator, RandomState state, Aquifer.FluidPicker fluids, Area area, int index) {
        // Walk a compact window, not a line extending thousands of blocks away.
        var pos = new ChunkPos(area.chunkX().addSaturated((index & 15) - 8), area.chunkZ().addSaturated(((index >> 4) & 15) - 8));
        var chunk = new ProtoChunk(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
        chunk.getOrCreateNoiseChunk(c -> NoiseChunk.forChunk(c, state, DensityFunctions.BeardifierMarker.INSTANCE, generator.generatorSettings().value(), fluids, Blender.empty()));
        generator.createBiomes(BuiltinRegistries.BIOME, Runnable::run, state, Blender.empty(), null, chunk).join();
        chunk.setStatus(ChunkStatus.BIOMES);
        generator.fillFromNoise(Runnable::run, Blender.empty(), state, null, chunk).join();
        long checksum = 0;
        for (var section : chunk.getSections()) {
            for (int y = 0; y < 16; ++y)
                for (int x = 0; x < 16; ++x)
                    for (int z = 0; z < 16; ++z) checksum = checksum * 31 + Block.getId(section.getBlockState(x, y, z));
            for (int y = 0; y < 4; ++y)
                for (int x = 0; x < 4; ++x)
                    for (int z = 0; z < 4; ++z) checksum = checksum * 31 + BuiltinRegistries.BIOME.getId(section.getNoiseBiome(x, y, z).value());
        }
        for (var positions : chunk.getPostProcessing()) checksum = checksum * 31 + (positions == null ? 0 : positions.hashCode());
        for (var positions : chunk.getPackedLights()) checksum = checksum * 31 + (positions == null ? 0 : positions.hashCode());
        checksum = checksum * 31 + Arrays.hashCode(chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG).getRawData());
        checksum = checksum * 31 + Arrays.hashCode(chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getRawData());
        return checksum;
    }
}
