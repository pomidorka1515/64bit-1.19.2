package net.minecraft.client.renderer;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

/** Real chunk/section storage reads used during meshing, collision and lighting. */
public final class ChunkStorageHotspotProbe {
    private static final int COUNT = ClientHotspotPerformanceProbe.OPERATIONS;

    public static void main(String[] args) {
        if (args[0].equals("packed")) {
            packed();
            return;
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (args[0].equals("sections")) {
            sections();
            return;
        }
        for (int bits : new int[] {0, 160, 1024})
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = bits == 0 ? Int1088.fromLong(-32) : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                ProtoChunk chunk = new ProtoChunk(new ChunkPos(base.shiftRight(4), base.negate().shiftRight(4)), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
                BlockPos[] positions = new BlockPos[4096];
                BlockState stone = Blocks.STONE.defaultBlockState();
                for (int i = 0; i < positions.length; ++i) {
                    positions[i] = new BlockPos(base.addSaturated(i & 15), 64 + (i >>> 8), base.negate().addSaturated((i >>> 4) & 15));
                    chunk.setBlockState(positions[i], (i & 3) == 0 ? Blocks.WATER.defaultBlockState() : stone, false);
                }
                for (boolean mutable : new boolean[] {false, true}) {
                    BlockPos[] queries = new BlockPos[positions.length];
                    for (int i = 0; i < queries.length; ++i) queries[i] = mutable ? positions[i].mutable() : positions[i];
                    ClientHotspotPerformanceProbe.measure(
                            "proto block bits=" + bits + " sign=" + sign + " mutable=" + mutable,
                            () -> {
                                long sum = 0;
                                for (int i = 0; i < COUNT; ++i)
                                    if (chunk.getBlockState(queries[(i * 73) & 4095]) == stone)
                                        ++sum;
                                return sum;
                            });
                    ClientHotspotPerformanceProbe.measure(
                            "proto fluid bits=" + bits + " sign=" + sign + " mutable=" + mutable,
                            () -> {
                                long sum = 0;
                                for (int i = 0; i < COUNT; ++i)
                                    if (!chunk.getFluidState(queries[(i * 73) & 4095]).isEmpty())
                                        ++sum;
                                return sum;
                            });
                }
            }
    }

    private static void sections() {
        BlockState[] common = {
                Blocks.AIR.defaultBlockState(),
                Blocks.STONE.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                Blocks.DIRT.defaultBlockState(),
                Blocks.GRASS_BLOCK.defaultBlockState(),
                Blocks.SAND.defaultBlockState(),
                Blocks.GRAVEL.defaultBlockState(),
                Blocks.OAK_LOG.defaultBlockState()};
        BlockState[] palette = new BlockState[300];
        System.arraycopy(common, 0, palette, 0, common.length);
        int next = common.length;
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            boolean present = false;
            for (BlockState entry : common)
                if (entry == state)
                    present = true;
            if (!present)
                palette[next++] = state;
            if (next == palette.length)
                break;
        }
        for (int size : new int[] {1, 2, 8, 17, 64, 256, 300}) {
            LevelChunkSection section = new LevelChunkSection(4, BuiltinRegistries.BIOME);
            for (int i = 0; i < 4096; ++i) section.setBlockState(i & 15, i >>> 8, (i >>> 4) & 15, palette[i % size]);
            for (boolean scattered : new boolean[] {false, true}) {
                ClientHotspotPerformanceProbe.measure(
                        "section read palette=" + size + " scattered=" + scattered,
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < COUNT; ++i) {
                                int p = (scattered ? i * 73 : i) & 4095;
                                if (!section.getBlockState(p & 15, p >>> 8, (p >>> 4) & 15).isAir())
                                    ++sum;
                            }
                            return sum;
                        });
            }
            ClientHotspotPerformanceProbe.measure(
                    "section fluid palette=" + size,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < COUNT; ++i) {
                            int p = (i * 73) & 4095;
                            if (!section.getFluidState(p & 15, p >>> 8, (p >>> 4) & 15).isEmpty())
                                ++sum;
                        }
                        return sum;
                    });
        }
    }

    private static void packed() {
        for (int bits : new int[] {4, 5, 9, 15}) {
            SimpleBitStorage storage = new SimpleBitStorage(bits, 4096);
            int mask = (1 << bits) - 1;
            for (int i = 0; i < 4096; ++i) storage.set(i, i & mask);
            ClientHotspotPerformanceProbe.measure(
                    "packed read bits=" + bits,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < COUNT; ++i) sum += storage.get((i * 73) & 4095);
                        return sum;
                    });
            // Fixed values leave the fixture in the same state after each invocation.
            ClientHotspotPerformanceProbe.measure(
                    "packed write+read bits=" + bits,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < COUNT; ++i) {
                            int p = (i * 73) & 4095;
                            storage.set(p, p & mask);
                            sum += storage.get(p);
                        }
                        return sum;
                    });
        }
        for (boolean empty : new boolean[] {true, false}) {
            DataLayer layer = new DataLayer();
            if (!empty)
                for (int i = 0; i < 4096; ++i) layer.set(i & 15, i >>> 8, (i >>> 4) & 15, i & 15);
            ClientHotspotPerformanceProbe.measure(
                    "light nibble read empty=" + empty,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < COUNT; ++i) {
                            int p = (i * 73) & 4095;
                            sum += layer.get(p & 15, p >>> 8, (p >>> 4) & 15);
                        }
                        return sum;
                    });
        }
    }
}
