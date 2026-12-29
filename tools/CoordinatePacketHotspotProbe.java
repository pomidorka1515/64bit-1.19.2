package net.minecraft.client.renderer;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;

/** Coordinate codecs only: no sockets, compression, packet dispatch or buffer allocation. */
public final class CoordinatePacketHotspotProbe {
    private static final int SIZE = 256;
    private static final int COUNT = (ClientHotspotPerformanceProbe.OPERATIONS / SIZE) * SIZE;

    public static void main(String[] args) {
        String mode = args[0];
        if (!mode.equals("blocks") && !mode.equals("chunks") && !mode.equals("sections")) {
            throw new IllegalArgumentException("Unknown coordinate codec: " + mode);
        }
        for (int bits : new int[] {0, 160, 1024})
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = bits == 0 ? Int1088.fromLong(sign * 1024L) : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                BlockPos[] blocks = new BlockPos[SIZE];
                ChunkPos[] chunks = new ChunkPos[SIZE];
                SectionPos[] sections = new SectionPos[SIZE];
                for (int i = 0; i < SIZE; ++i) {
                    blocks[i] = new BlockPos(base.addSaturated(i * 73), (i & 383) - 64, base.negate().addSaturated(-i * 37));
                    chunks[i] = new ChunkPos(blocks[i]);
                    sections[i] = SectionPos.of(blocks[i]);
                }
                FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(SIZE * 288, SIZE * 288));
                try {
                    for (int i = 0; i < SIZE; ++i) write(buffer, mode, blocks[i], chunks[i], sections[i]);
                    int encodedBytes = buffer.writerIndex();
                    long batchChecksum = 0;
                    for (int i = 0; i < SIZE; ++i) {
                        Object decoded = read(buffer, mode);
                        Object expected = mode.equals("blocks") ? blocks[i] : mode.equals("chunks") ? chunks[i]
                                                                                                    : sections[i];
                        if (!decoded.equals(expected))
                            throw new AssertionError("Coordinate round-trip mismatch");
                        batchChecksum += decoded.hashCode();
                    }
                    if (buffer.isReadable())
                        throw new AssertionError("Unread coordinate bytes");
                    String label = "coordinate packet " + mode + " bits=" + bits + " sign=" + sign;
                    long written =
                            ClientHotspotPerformanceProbe.measure(
                                    label + " encode",
                                    COUNT,
                                    () -> {
                                        long sum = 0;
                                        for (int batch = 0; batch < COUNT / SIZE; ++batch) {
                                            buffer.clear();
                                            for (int i = 0; i < SIZE; ++i) write(buffer, mode, blocks[i], chunks[i], sections[i]);
                                            sum += buffer.writerIndex();
                                        }
                                        return sum;
                                    });
                    if (written != (long) encodedBytes * (COUNT / SIZE))
                        throw new AssertionError("Encoded length mismatch");
                    long decoded =
                            ClientHotspotPerformanceProbe.measure(
                                    label + " decode+hash",
                                    COUNT,
                                    () -> {
                                        long sum = 0;
                                        for (int batch = 0; batch < COUNT / SIZE; ++batch) {
                                            buffer.readerIndex(0);
                                            for (int i = 0; i < SIZE; ++i) sum += read(buffer, mode).hashCode();
                                        }
                                        return sum;
                                    });
                    if (decoded != batchChecksum * (COUNT / SIZE))
                        throw new AssertionError("Decoded checksum mismatch");
                } finally {
                    buffer.release();
                }
            }
    }

    private static void write(FriendlyByteBuf buffer, String mode, BlockPos block, ChunkPos chunk, SectionPos section) {
        switch (mode) {
            case "blocks" -> buffer.writeBlockPos(block);
            case "chunks" -> buffer.writeChunkPos(chunk);
            case "sections" -> buffer.writeSectionPos(section);
            default -> throw new IllegalArgumentException(mode);
        }
    }

    private static Object read(FriendlyByteBuf buffer, String mode) {
        return switch (mode) {
            case "blocks" -> buffer.readBlockPos();
            case "chunks" -> buffer.readChunkPos();
            case "sections" -> buffer.readSectionPos();
            default -> throw new IllegalArgumentException(mode);
        };
    }
}
