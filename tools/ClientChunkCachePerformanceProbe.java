package net.minecraft.client.multiplayer;

import java.lang.reflect.Field;
import java.util.Arrays;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import sun.misc.Unsafe;

/** Loaded stationary-neighborhood lookups; not a frame-time or FPS benchmark. */
public final class ClientChunkCachePerformanceProbe {
    private static volatile int sink;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Unsafe unsafe = (Unsafe) field.get(null);
        for (int bits : new int[] {0, 160, 512, 1024}) {
            Int1088 center = bits == 0 ? Int1088.fromLong(-12345) : Int1088.ONE.shiftLeftSaturated(bits);
            ClientChunkCache cache = (ClientChunkCache) unsafe.allocateInstance(ClientChunkCache.class);
            cache.storage = cache.new Storage(5);
            cache.updateViewCenter(center, center);
            Int1088[] coords = new Int1088[64];
            long[][] words = new long[64][Int1088.LIMBS];
            for (int i = 0; i < coords.length; ++i) {
                coords[i] = center.addSaturated(i % 11 - 5);
                coords[i].copyFixed(words[i], 0);
                for (Int1088 z : coords) {
                    if (z == null) continue;
                    LevelChunk chunk = (LevelChunk) unsafe.allocateInstance(LevelChunk.class);
                    Field pos = ChunkAccess.class.getDeclaredField("chunkPos");
                    pos.setAccessible(true);
                    pos.set(chunk, new ChunkPos(coords[i], z));
                    cache.storage.chunks.set(cache.storage.getIndex(coords[i], z), chunk);
                    // Populate the transpose as well.
                    LevelChunk transpose = (LevelChunk) unsafe.allocateInstance(LevelChunk.class);
                    pos.set(transpose, new ChunkPos(z, coords[i]));
                    cache.storage.chunks.set(cache.storage.getIndex(z, coords[i]), transpose);
                }
            }
            for (int mode = 0; mode < (bits == 0 ? 3 : 2); ++mode) {
                double[] samples = new double[7];
                for (int round = -8; round < samples.length; ++round) {
                    int checksum = 0;
                    long start = System.nanoTime();
                    for (int i = 0; i < 1000000; ++i) {
                        int x = i & 63, z = (i >>> 6) & 63;
                        LevelChunk chunk = switch (mode) {
                            case 0 -> cache.getChunk(coords[x], coords[z], ChunkStatus.FULL, false);
                            case 1 -> cache.getChunk(words[x], coords[x].limbCount(), words[z], coords[z].limbCount(), ChunkStatus.FULL, false);
                            default -> cache.getChunk(coords[x].lowLimb(), coords[z].lowLimb(), ChunkStatus.FULL, false);
                        };
                        if (chunk != null) checksum += (int) chunk.getPos().xLow();
                    }
                    long elapsed = System.nanoTime() - start;
                    sink = checksum;
                    if (round >= 0) samples[round] = elapsed / 1000000.0;
                }
                Arrays.sort(samples);
                System.out.printf("bits=%d mode=%s median=%.2f ns/lookup checksum=%d%n", bits,
                        mode == 0 ? "Int1088" : mode == 1 ? "borrowed" : "long", samples[3], sink);
            }
        }
    }
}
