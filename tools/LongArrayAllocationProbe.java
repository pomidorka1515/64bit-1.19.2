package net.minecraft.core;

import net.minecraft.client.renderer.HotspotMeasurement;

/** Headless traversal allocation comparison; use the same inputs for both revisions. */
public final class LongArrayAllocationProbe {
    private static volatile Cursor3D escapedCursor;

    public static void main(String[] args) {
        for (int bits : new int[] {0, 160, 1024}) {
            BlockPos[] centers = new BlockPos[32];
            Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            for (int i = 0; i < centers.length; ++i) {
                Int1088 x = base.addSaturated(i * 257L - 4096);
                centers[i] = new BlockPos(x, 64, x.negate());
            }
            HotspotMeasurement.measure("manhattan-" + bits, centers.length * 17 * 9 * 17, () -> search(centers));
            HotspotMeasurement.measure("cursor-construction-" + bits, 10000, () -> cursors(centers));
        }
    }

    private static long search(BlockPos[] centers) {
        long checksum = 1;
        for (BlockPos center : centers) {
            for (BlockPos pos : BlockPos.withinManhattan(center, 8, 4, 8)) {
                checksum += pos.xLow() * 31 + pos.zLow() + pos.getY() + pos.xLimb(16);
            }
        }
        return checksum;
    }

    private static long cursors(BlockPos[] centers) {
        long checksum = 1;
        for (int i = 0; i < 10000; ++i) {
            BlockPos center = centers[i & 31];
            Cursor3D cursor = new Cursor3D(center.getX(), 0, center.getZ(), center.getX(), 2, center.getZ());
            // Keep the constructor's storage observable, even with escape analysis.
            escapedCursor = cursor;
            while (cursor.advance()) checksum += cursor.nextXLimb(0) + cursor.nextZLimb(0) + cursor.nextY();
        }
        return checksum;
    }
}
