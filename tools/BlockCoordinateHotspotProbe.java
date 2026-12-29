package net.minecraft.client.renderer;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ChunkPosMap;

/** Coordinate operations used by mesh building, light propagation and chunk caches. */
public final class BlockCoordinateHotspotProbe {
    private static final int COUNT = ClientHotspotPerformanceProbe.OPERATIONS;
    private static final Direction[] DIRECTIONS = Direction.values();

    public static void main(String[] args) {
        String mode = args[0];
        for (int bits : new int[] {0, 160, 1024})
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = bits == 0 ? Int1088.fromLong(sign * 32L) : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                for (boolean mutable : new boolean[] {false, true}) {
                    BlockPos[] positions = new BlockPos[1024];
                    Map<ChunkPos, Integer> chunks = new HashMap<>();
                    ChunkPosMap<Integer> rawChunks = new ChunkPosMap<>();
                    ChunkPos[] keys = new ChunkPos[1024];
                    for (int i = 0; i < positions.length; ++i) {
                        BlockPos pos = new BlockPos(base.addSaturated((i & 31) - 16), 64 + (i & 15), base.negate().addSaturated((i >>> 5) - 16));
                        positions[i] = mutable ? pos.mutable() : pos;
                        ChunkPos key = new ChunkPos(pos);
                        chunks.put(key, 1);
                        rawChunks.put(key, Integer.valueOf(1));
                        keys[i] = new ChunkPos(pos); // Equal, not identical, lookup keys.
                    }
                    BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
                    String label = mode + " bits=" + bits + " sign=" + sign + " mutable=" + mutable;
                    switch (mode) {
                        case "neighbors" -> {
                            long immutable =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " allocating",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) {
                                                    BlockPos p = positions[i & 1023].relative(DIRECTIONS[i % 6]);
                                                    sum += p.xLow() ^ p.zLow() ^ p.getY();
                                                }
                                                return sum;
                                            });
                            long reused =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " scratch",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) {
                                                    scratch.setWithOffset(positions[i & 1023], DIRECTIONS[i % 6]);
                                                    sum += scratch.xLow() ^ scratch.zLow() ^ scratch.getY();
                                                }
                                                return sum;
                                            });
                            if (immutable != reused)
                                throw new AssertionError("Neighbor checksum mismatch");
                        }
                        case "sections" -> {
                            ClientHotspotPerformanceProbe.measure(
                                    label + " construct+contains",
                                    () -> {
                                        long sum = 0;
                                        for (int i = 0; i < COUNT; ++i) {
                                            BlockPos p = positions[i & 1023];
                                            SectionPos section = SectionPos.of(p);
                                            if (!section.contains(p))
                                                throw new AssertionError("Section does not contain block");
                                            sum += section.hashCode() + SectionPos.sectionRelativePos(p);
                                        }
                                        return sum;
                                    });
                        }
                        case "chunk-map" -> {
                            long expected =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " existing-key",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) sum += chunks.get(keys[i & 1023]);
                                                return sum;
                                            });
                            long actual =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " block-to-key",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) sum += chunks.get(new ChunkPos(positions[i & 1023]));
                                                return sum;
                                            });
                            if (actual != expected || actual != COUNT)
                                throw new AssertionError("Chunk lookup mismatch");
                            long cached =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " cached-block-key",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) sum += chunks.get(positions[i & 1023].chunkPosition());
                                                return sum;
                                            });
                            if (cached != expected)
                                throw new AssertionError("Cached chunk lookup mismatch");
                            long raw =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " raw-block-hit",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) sum += rawChunks.getContaining(positions[i & 1023]);
                                                return sum;
                                            });
                            if (raw != expected)
                                throw new AssertionError("Raw chunk lookup mismatch");
                            ClientHotspotPerformanceProbe.measure(
                                    label + " miss",
                                    () -> {
                                        long sum = 0;
                                        for (int i = 0; i < COUNT; ++i) {
                                            if (chunks.get(new ChunkPos(positions[i & 1023].offset(4096L, 0, 4096L))) == null)
                                                ++sum;
                                        }
                                        return sum;
                                    });
                            long rawMisses =
                                    ClientHotspotPerformanceProbe.measure(
                                            label + " raw-offset-miss",
                                            () -> {
                                                long sum = 0;
                                                for (int i = 0; i < COUNT; ++i) {
                                                    if (rawChunks.getContaining(positions[i & 1023], 4096L, 4096L) == null)
                                                        ++sum;
                                                }
                                                return sum;
                                            });
                            if (rawMisses != COUNT)
                                throw new AssertionError("Raw chunk miss mismatch");
                        }
                        default -> throw new IllegalArgumentException(mode);
                    }
                }
            }
    }
}
