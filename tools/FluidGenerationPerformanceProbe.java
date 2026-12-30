package net.minecraft.world.level.material;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Registry;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import sun.misc.Unsafe;

/** Actual fluid ticks and chunk finalization, without saves, rendering or server IO. */
public final class FluidGenerationPerformanceProbe {
    private record Workload(String label, int operations, LongSupplier run) {}

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Registry.FLUID.bindTags(Map.of(
                FluidTags.WATER, List.of(Fluids.WATER.builtInRegistryHolder(), Fluids.FLOWING_WATER.builtInRegistryHolder()),
                FluidTags.LAVA, List.of(Fluids.LAVA.builtInRegistryHolder(), Fluids.FLOWING_LAVA.builtInRegistryHolder())));
        List<Workload> workloads = new ArrayList<>();
        for (int bits : new int[] {0, 160, 1024}) {
            Int1088 axis = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            BlockPos origin = new BlockPos(axis, 72, axis);
            for (String mode : new String[] {"interior", "falling", "ledge"}) {
                ProbeLevel level = allocate(ProbeLevel.class);
                level.origin = origin;
                level.mode = mode;
                level.writes = new HashMap<>();
                workloads.add(new Workload("water tick bits=" + bits + " " + mode, 1000, () -> {
                    level.checksum = 0;
                    for (int i = 0; i < 1000; ++i) {
                        level.writes.clear();
                        Fluids.WATER.defaultFluidState().tick(level, origin);
                    }
                    return level.checksum;
                }));
            }
            ProbeLevel level = allocate(ProbeLevel.class);
            level.origin = origin;
            level.mode = "interior";
            level.registries = RegistryAccess.builtinCopy().freeze();
            LevelChunk chunk = new LevelChunk(level, new ChunkPos(origin));
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(72));
            for (int y = 0; y < 16; ++y)
                for (int x = 0; x < 16; ++x)
                    for (int z = 0; z < 16; ++z) section.setBlockState(x, y, z, Blocks.WATER.defaultBlockState());
            workloads.add(new Workload("water postprocess bits=" + bits + " source-volume", 4096, () -> {
                int index = chunk.getSectionIndex(72);
                for (int y = 0; y < 16; ++y)
                    for (int x = 0; x < 16; ++x)
                        for (int z = 0; z < 16; ++z)
                            chunk.addPackedPostProcess(ProtoChunk.packOffsetCoordinates(x, y, z), index);
                chunk.postProcessGeneration();
                return chunk.getPostProcessing()[index].size();
            }));

            ProbeLevel sheetLevel = allocate(ProbeLevel.class);
            sheetLevel.mode = "sheet";
            sheetLevel.registries = level.registries;
            sheetLevel.chunk = new LevelChunk(sheetLevel, new ChunkPos(origin));
            LevelChunkSection sheet = sheetLevel.chunk.getSection(sheetLevel.chunk.getSectionIndex(72));
            for (int x = 0; x < 16; ++x)
                for (int z = 0; z < 16; ++z) sheet.setBlockState(x, 8, z, Blocks.WATER.defaultBlockState());
            workloads.add(new Workload("water postprocess bits=" + bits + " floating-sheet", 196, () -> {
                sheetLevel.checksum = 0;
                int index = sheetLevel.chunk.getSectionIndex(72);
                for (int x = 0; x < 16; ++x)
                    for (int z = 0; z < 16; ++z) sheet.setBlockState(x, 7, z, Blocks.AIR.defaultBlockState());
                for (int x = 1; x < 15; ++x)
                    for (int z = 1; z < 15; ++z)
                        sheetLevel.chunk.addPackedPostProcess(ProtoChunk.packOffsetCoordinates(x, 8, z), index);
                sheetLevel.chunk.postProcessGeneration();
                return sheetLevel.checksum;
            }));
        }
        // Exercise every coordinate width before reporting any case, so JIT
        // compilation of wide cursors is not charged to the first distant case.
        for (int i = 0; i < 20; ++i)
            for (Workload workload : workloads) workload.run().getAsLong();
        for (Workload workload : workloads)
            HotspotMeasurement.measure(workload.label(), workload.operations(), workload.run());
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }

    private static final class ProbeLevel extends ServerLevel {
        BlockPos origin;
        String mode;
        Map<BlockPos, BlockState> writes;
        RegistryAccess registries;
        LevelChunk chunk;
        long checksum;

        private ProbeLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (this.mode.equals("sheet")) return this.chunk.getBlockState(pos);
            if (this.mode.equals("interior")) return Blocks.WATER.defaultBlockState();
            BlockState written = this.writes.get(pos);
            if (written != null) return written;
            if (pos.equals(this.origin)) return Blocks.WATER.defaultBlockState();
            if (this.mode.equals("ledge") && pos.getY() < this.origin.getY()) return Blocks.STONE.defaultBlockState();
            return Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return this.getBlockState(pos).getFluidState();
        }

        @Override
        public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursion) {
            if (this.mode.equals("sheet")) {
                this.chunk.getSection(this.chunk.getSectionIndex(pos.getY())).setBlockState((int) pos.xLow() & 15, pos.getY() & 15, (int) pos.zLow() & 15, state);
            } else {
                this.writes.put(pos.immutable(), state);
            }
            this.checksum = this.checksum * 31 + state.getFluidState().getAmount() * 16 + flags;
            return true;
        }

        @Override
        public RegistryAccess registryAccess() {
            return this.registries;
        }

        @Override
        public int getMinBuildHeight() {
            return 0;
        }

        @Override
        public int getHeight() {
            return 128;
        }
    }
}
