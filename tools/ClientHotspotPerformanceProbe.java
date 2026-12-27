package net.minecraft.client.renderer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;

/** Headless, non-gating microbenchmarks; not an FPS or chunk-throughput test. */
public final class ClientHotspotPerformanceProbe extends HotspotMeasurement {
    public static void main(String[] args) {
        for (int bits : new int[] {0, 160, 1024}) {
            for (int sign : new int[] {-1, 1}) {
                Int1088 first = bits == 0 ? Int1088.fromLong(-16)
                        : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                ViewArea.AxisIndex axis = new ViewArea.AxisIndex(first, 33);
                BlockPos[] positions = new BlockPos[1024];
                for (int i = 0; i < positions.length; ++i) {
                    Int1088 block = axis.blocks[i % 33].addSaturated(i & 15);
                    positions[i] = new BlockPos(block, 64, block);
                }
                String label = "render-index bits=" + bits + " sign=" + sign;
                long old = measure(label + " remainder", () -> lookup(positions, axis, false));
                long next = measure(label + " window", () -> lookup(positions, axis, true));
                if (old != next) throw new AssertionError("Index checksum mismatch");
            }
        }
    }

    private static long lookup(BlockPos[] positions, ViewArea.AxisIndex axis, boolean optimized) {
        long checksum = 0;
        for (int i = 0; i < OPERATIONS; ++i) {
            BlockPos pos = positions[i & 1023];
            checksum += optimized ? axis.slot(axis.blockOffset(pos, true))
                    : ViewArea.floorMod(pos.getX().shiftRight(4), 33);
        }
        return checksum;
    }
}
