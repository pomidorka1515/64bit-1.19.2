package net.minecraft.client.renderer;

import io.netty.buffer.Unpooled;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/** Public 1.19.2 API counterparts of the fork's headless workloads. No wide-coordinate shims. */
public final class ExternalTreeHotspotProbe extends HotspotMeasurement {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        if (!SharedConstants.getCurrentVersion().getName().equals("1.19.2")) {
            throw new IllegalArgumentException("External hotspot probes require Minecraft 1.19.2");
        }
        switch (args[0]) {
            case "neighbors", "sections", "chunk-map" -> coordinates(args[0]);
            case "biome" -> biome();
            case "chunks" -> chunks();
            case "section-storage" -> sections();
            case "packed" -> packed();
            case "visibility" -> visibility();
            case "noise" -> noise();
            case "blocks", "chunk-packets", "section-packets" -> packets(args[0]);
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    private static void coordinates(String mode) {
        Direction[] directions = Direction.values();
        for (int sign : new int[] {-1, 1})
            for (boolean mutable : new boolean[] {false, true}) {
                int base = sign * 32;
                BlockPos[] positions = new BlockPos[1024];
                Map<ChunkPos, Integer> chunks = new HashMap<>();
                ChunkPos[] keys = new ChunkPos[1024];
                for (int i = 0; i < positions.length; ++i) {
                    BlockPos pos = new BlockPos(base + (i & 31) - 16, 64 + (i & 15), -base + (i >>> 5) - 16);
                    positions[i] = mutable ? pos.mutable() : pos;
                    chunks.put(new ChunkPos(pos), 1);
                    keys[i] = new ChunkPos(pos);
                }
                BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
                String label = mode + " bits=0 sign=" + sign + " mutable=" + mutable;
                switch (mode) {
                    case "neighbors" -> {
                        long allocating =
                                measure(
                                        label + " allocating",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < OPERATIONS; ++i) {
                                                BlockPos p = positions[i & 1023].relative(directions[i % 6]);
                                                sum += p.getX() ^ p.getZ() ^ p.getY();
                                            }
                                            return sum;
                                        });
                        long reused =
                                measure(
                                        label + " scratch",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < OPERATIONS; ++i) {
                                                scratch.setWithOffset(positions[i & 1023], directions[i % 6]);
                                                sum += scratch.getX() ^ scratch.getZ() ^ scratch.getY();
                                            }
                                            return sum;
                                        });
                        if (allocating != reused)
                            throw new AssertionError("Neighbor checksum mismatch");
                    }
                    case "sections" ->
                        measure(
                                label + " construct+contains",
                                () -> {
                                    long sum = 0;
                                    for (int i = 0; i < OPERATIONS; ++i) {
                                        BlockPos p = positions[i & 1023];
                                        SectionPos section = SectionPos.of(p);
                                        if (section.x() != p.getX() >> 4 || section.y() != p.getY() >> 4 || section.z() != p.getZ() >> 4) {
                                            throw new AssertionError("Section does not contain block");
                                        }
                                        sum += section.hashCode() + SectionPos.sectionRelativePos(p);
                                    }
                                    return sum;
                                });
                    case "chunk-map" -> {
                        long expected =
                                measure(
                                        label + " existing-key",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < OPERATIONS; ++i) sum += chunks.get(keys[i & 1023]);
                                            return sum;
                                        });
                        long actual =
                                measure(
                                        label + " block-to-key",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < OPERATIONS; ++i) sum += chunks.get(new ChunkPos(positions[i & 1023]));
                                            return sum;
                                        });
                        if (actual != expected || actual != OPERATIONS)
                            throw new AssertionError("Chunk lookup mismatch");
                        long misses =
                                measure(
                                        label + " miss",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < OPERATIONS; ++i) {
                                                if (chunks.get(new ChunkPos(positions[i & 1023].offset(4096, 0, 4096))) == null)
                                                    ++sum;
                                            }
                                            return sum;
                                        });
                        if (misses != OPERATIONS)
                            throw new AssertionError("Chunk miss mismatch");
                    }
                }
            }
    }

    private static void biome() {
        long[] selected = new long[1];
        BiomeManager manager =
                new BiomeManager(
                        (x, y, z) -> {
                            selected[0] = (x * 31L + y) * 31 + z;
                            return null;
                        },
                        1234);
        for (boolean mutable : new boolean[] {false, true}) {
            BlockPos[] positions = new BlockPos[1024];
            for (int i = 0; i < positions.length; ++i) {
                BlockPos pos = new BlockPos(i & 31, 64 + (i & 15), i >>> 5);
                positions[i] = mutable ? pos.mutable() : pos;
            }
            measure(
                    "biome bits=0 mutable=" + mutable,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i) {
                            manager.getBiome(positions[i & 1023]);
                            sum += selected[0];
                        }
                        return sum;
                    });
        }
    }

    private static void chunks() {
        Bootstrap.bootStrap();
        int base = -32;
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(base >> 4, -base >> 4), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), BuiltinRegistries.BIOME, null);
        BlockPos[] positions = new BlockPos[4096];
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int i = 0; i < positions.length; ++i) {
            positions[i] = new BlockPos(base + (i & 15), 64 + (i >>> 8), -base + ((i >>> 4) & 15));
            chunk.setBlockState(positions[i], (i & 3) == 0 ? Blocks.WATER.defaultBlockState() : stone, false);
        }
        for (boolean mutable : new boolean[] {false, true}) {
            BlockPos[] queries = new BlockPos[positions.length];
            for (int i = 0; i < queries.length; ++i) queries[i] = mutable ? positions[i].mutable() : positions[i];
            measure(
                    "proto block bits=0 mutable=" + mutable,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i)
                            if (chunk.getBlockState(queries[(i * 73) & 4095]) == stone)
                                ++sum;
                        return sum;
                    });
            measure(
                    "proto fluid bits=0 mutable=" + mutable,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i)
                            if (!chunk.getFluidState(queries[(i * 73) & 4095]).isEmpty())
                                ++sum;
                        return sum;
                    });
        }
    }

    private static void sections() {
        Bootstrap.bootStrap();
        BlockState[] palette = {
                Blocks.AIR.defaultBlockState(),
                Blocks.STONE.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                Blocks.DIRT.defaultBlockState(),
                Blocks.GRASS_BLOCK.defaultBlockState(),
                Blocks.SAND.defaultBlockState(),
                Blocks.GRAVEL.defaultBlockState(),
                Blocks.OAK_LOG.defaultBlockState()};
        for (int size : new int[] {1, 2, 8}) {
            LevelChunkSection section = new LevelChunkSection(4, BuiltinRegistries.BIOME);
            for (int i = 0; i < 4096; ++i) section.setBlockState(i & 15, i >>> 8, (i >>> 4) & 15, palette[i % size]);
            for (boolean scattered : new boolean[] {false, true}) {
                measure(
                        "section read palette=" + size + " scattered=" + scattered,
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < OPERATIONS; ++i) {
                                int p = (scattered ? i * 73 : i) & 4095;
                                if (!section.getBlockState(p & 15, p >>> 8, (p >>> 4) & 15).isAir())
                                    ++sum;
                            }
                            return sum;
                        });
            }
            measure(
                    "section fluid palette=" + size,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i) {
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
            measure(
                    "packed read bits=" + bits,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i) sum += storage.get((i * 73) & 4095);
                        return sum;
                    });
            measure(
                    "packed write+read bits=" + bits,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i) {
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
            measure(
                    "light nibble read empty=" + empty,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPERATIONS; ++i) {
                            int p = (i * 73) & 4095;
                            sum += layer.get(p & 15, p >>> 8, (p >>> 4) & 15);
                        }
                        return sum;
                    });
        }
    }

    private static void visibility() {
        Direction[] directions = Direction.values();
        for (String layout : new String[] {"empty", "solid", "wall", "checker"}) {
            BlockPos[] positions = new BlockPos[4096];
            int used = 0;
            for (int i = 0; i < 4096; ++i) {
                int x = i & 15, y = i >>> 8, z = (i >>> 4) & 15;
                if (layout.equals("solid") || layout.equals("wall") && x == 8 || layout.equals("checker") && ((x + y + z) & 1) == 0) {
                    positions[used++] = new BlockPos(x, y, z);
                }
            }
            int count = used;
            for (boolean mutable : new boolean[] {false, true}) {
                BlockPos[] queries = new BlockPos[count];
                for (int i = 0; i < count; ++i) queries[i] = mutable ? positions[i].mutable() : positions[i];
                long result =
                        measure(
                                "visibility build+resolve bits=0 layout=" + layout + " mutable=" + mutable,
                                32,
                                () -> {
                                    long sum = 0;
                                    for (int repeat = 0; repeat < 32; ++repeat) {
                                        VisGraph graph = new VisGraph();
                                        for (BlockPos pos : queries) graph.setOpaque(pos);
                                        VisibilitySet visible = graph.resolve();
                                        for (Direction from : directions)
                                            for (Direction to : directions) {
                                                if (visible.visibilityBetween(from, to))
                                                    ++sum;
                                            }
                                    }
                                    return sum;
                                });
                // Empty sections expose all 36 pairs; solid sections expose none.
                if (layout.equals("empty") && result != 32 * 36 || layout.equals("solid") && result != 0) {
                    throw new AssertionError("Visibility mismatch: " + layout);
                }
            }
        }
    }

    private static void noise() {
        Bootstrap.bootStrap();
        NormalNoise noise = NormalNoise.create(RandomSource.create(1234), -7, 1, 1, 1, 1);
        for (boolean shifted : new boolean[] {false, true}) {
            measure(
                    "normal-noise public getValue bits=0 shifted=" + shifted,
                    4096,
                    () -> {
                        double sum = 0;
                        for (int i = 0; i < 4096; ++i) {
                            double x = ((i & 31) - 16) * 0.25 + (shifted ? 0.375 : 0);
                            double z = (((i & 1023) >>> 5) - 16) * 0.25 + (shifted ? -0.625 : 0);
                            sum += noise.getValue(x, ((i & 127) - 64) * 0.125, z);
                        }
                        if (!Double.isFinite(sum))
                            throw new AssertionError("Non-finite noise");
                        return Double.doubleToLongBits(sum);
                    });
        }
    }

    private static void packets(String mode) {
        int size = 256, count = OPERATIONS / size * size;
        for (int sign : new int[] {-1, 1}) {
            Object[] values = new Object[size];
            for (int i = 0; i < size; ++i) {
                BlockPos block = new BlockPos(sign * 1024 + i * 73, (i & 383) - 64, -sign * 1024 - i * 37);
                values[i] = mode.equals("blocks") ? block : mode.equals("chunk-packets") ? new ChunkPos(block)
                                                                                         : SectionPos.of(block);
            }
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(size * 288, size * 288));
            try {
                for (Object value : values) write(buffer, value);
                int encodedBytes = buffer.writerIndex();
                long batchChecksum = 0;
                for (Object value : values) {
                    Object decoded = read(buffer, mode);
                    if (!decoded.equals(value))
                        throw new AssertionError("Coordinate round-trip mismatch");
                    batchChecksum += decoded.hashCode();
                }
                if (buffer.isReadable())
                    throw new AssertionError("Unread coordinate bytes");
                String label = "coordinate packet " + mode + " bits=0 sign=" + sign;
                long written =
                        measure(
                                label + " encode",
                                count,
                                () -> {
                                    long sum = 0;
                                    for (int batch = 0; batch < count / size; ++batch) {
                                        buffer.clear();
                                        for (Object value : values) write(buffer, value);
                                        sum += buffer.writerIndex();
                                    }
                                    return sum;
                                });
                if (written != (long) encodedBytes * (count / size))
                    throw new AssertionError("Encoded length mismatch");
                long decoded =
                        measure(
                                label + " decode+hash",
                                count,
                                () -> {
                                    long sum = 0;
                                    for (int batch = 0; batch < count / size; ++batch) {
                                        buffer.readerIndex(0);
                                        for (int i = 0; i < size; ++i) sum += read(buffer, mode).hashCode();
                                    }
                                    return sum;
                                });
                if (decoded != batchChecksum * (count / size))
                    throw new AssertionError("Decoded checksum mismatch");
            } finally {
                buffer.release();
            }
        }
    }

    private static void write(FriendlyByteBuf buffer, Object value) {
        if (value instanceof BlockPos block)
            buffer.writeBlockPos(block);
        else if (value instanceof ChunkPos chunk)
            buffer.writeChunkPos(chunk);
        else
            buffer.writeSectionPos((SectionPos) value);
    }

    private static Object read(FriendlyByteBuf buffer, String mode) {
        return switch (mode) {
            case "blocks" -> buffer.readBlockPos();
            case "chunk-packets" -> buffer.readChunkPos();
            default -> buffer.readSectionPos();
        };
    }
}
