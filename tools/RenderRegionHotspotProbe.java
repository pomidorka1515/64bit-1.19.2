package net.minecraft.client.renderer.chunk;

import net.minecraft.client.renderer.ClientHotspotPerformanceProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;

/** The actual region-index helpers, with hits, misses, and mutable query positions. */
public final class RenderRegionHotspotProbe {
    public static void main(String[] args) {
        for (int bits : new int[] {0, 160, 1024})
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = bits == 0 ? Int1088.fromLong(-32) : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                Int1088 origin = base.shiftRight(4);
                RenderChunkRegion.BlockIndex index = new RenderChunkRegion.BlockIndex(origin, 4);
                for (boolean mutable : new boolean[] {false, true})
                    for (boolean misses : new boolean[] {false, true}) {
                        BlockPos[] positions = new BlockPos[1024];
                        for (int i = 0; i < positions.length; ++i) {
                            int offset = misses ? (i % 3 - 1) * 128 : i & 63;
                            BlockPos p = new BlockPos(base.addSaturated(offset), 64, base.addSaturated(offset));
                            positions[i] = mutable ? p.mutable() : p;
                        }
                        String label = "region bits=" + bits + " sign=" + sign + " mutable=" + mutable + " misses=" + misses;
                        long reference =
                                ClientHotspotPerformanceProbe.measure(
                                        label + " materialized",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < ClientHotspotPerformanceProbe.OPERATIONS; ++i) {
                                                sum += RenderChunkRegion.localBlockIndex(positions[i & 1023].getX(), origin, 4);
                                            }
                                            return sum;
                                        });
                        long direct =
                                ClientHotspotPerformanceProbe.measure(
                                        label + " direct",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < ClientHotspotPerformanceProbe.OPERATIONS; ++i) {
                                                sum += RenderChunkRegion.localBlockIndex(positions[i & 1023], true, origin, 4);
                                            }
                                            return sum;
                                        });
                        if (reference != direct)
                            throw new AssertionError("Region checksum mismatch");
                        long bounded =
                                ClientHotspotPerformanceProbe.measure(
                                        label + " bounded",
                                        () -> {
                                            long sum = 0;
                                            for (int i = 0; i < ClientHotspotPerformanceProbe.OPERATIONS; ++i) {
                                                sum += index.index(positions[i & 1023], true);
                                            }
                                            return sum;
                                        });
                        if (reference != bounded)
                            throw new AssertionError("Bounded region checksum mismatch");
                    }
            }
    }
}
