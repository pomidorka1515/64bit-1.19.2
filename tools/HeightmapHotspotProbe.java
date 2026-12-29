package net.minecraft.client.renderer;

import java.util.EnumSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;

/** Packed column lookup and incremental heightmap maintenance, without world generation. */
public final class HeightmapHotspotProbe {
    private static final int COUNT = HotspotMeasurement.OPERATIONS;

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
        for (int p = 0; p < 256; ++p) {
            chunk.setBlockState(new BlockPos(p & 15, height(p), p >>> 4), Blocks.STONE.defaultBlockState(), false);
        }
        Heightmap map = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE);
        Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.WORLD_SURFACE));
        verify(map);
        for (boolean scattered : new boolean[] {false, true}) {
            long actual =
                    HotspotMeasurement.measure(
                            "heightmap lookup scattered=" + scattered,
                            () -> {
                                long sum = 0;
                                for (int i = 0; i < COUNT; ++i) {
                                    int p = (scattered ? i * 73 : i) & 255;
                                    sum += map.getFirstAvailable(p & 15, p >>> 4);
                                }
                                return sum;
                            });
            long expected = 0;
            for (int i = 0; i < COUNT; ++i) expected += height((scattered ? i * 73 : i) & 255) + 1;
            if (actual != expected)
                throw new AssertionError("Height lookup mismatch");
        }
        long rejected =
                HotspotMeasurement.measure(
                        "heightmap below-surface update",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < COUNT; ++i) {
                                int p = (i * 73) & 255;
                                if (map.update(p & 15, height(p) - 2, p >>> 4, Blocks.STONE.defaultBlockState()))
                                    ++sum;
                            }
                            return sum;
                        });
        if (rejected != 0)
            throw new AssertionError("Below-surface update changed height");
        // One operation is a raise/remove pair. Removal scans back to the real chunk surface;
        // restoring every column makes each warmup/sample start with the same fixture.
        long changed =
                HotspotMeasurement.measure(
                        "heightmap raise+remove scan=8",
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < COUNT; ++i) {
                                int p = (i * 73) & 255;
                                int x = p & 15, z = p >>> 4, y = height(p) + 8;
                                if (map.update(x, y, z, Blocks.STONE.defaultBlockState()))
                                    ++sum;
                                if (map.update(x, y, z, Blocks.AIR.defaultBlockState()))
                                    ++sum;
                                sum += map.getFirstAvailable(x, z);
                            }
                            return sum;
                        });
        long expected = 2L * COUNT;
        for (int i = 0; i < COUNT; ++i) expected += height((i * 73) & 255) + 1;
        if (changed != expected)
            throw new AssertionError("Height update mismatch");
        verify(map);
    }

    private static int height(int p) {
        return 48 + ((p * 37) & 31);
    }

    private static void verify(Heightmap map) {
        for (int p = 0; p < 256; ++p) {
            if (map.getHighestTaken(p & 15, p >>> 4) != height(p))
                throw new AssertionError("Wrong column " + p);
        }
    }
}
