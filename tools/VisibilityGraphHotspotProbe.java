package net.minecraft.client.renderer;

import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;

/** Section rebuild occlusion graph construction plus resolve, not repeated resolve of a mutated graph. */
public final class VisibilityGraphHotspotProbe {
    public static void main(String[] args) {
        Direction[] directions = Direction.values();
        for (int bits : new int[] {0, 1024}) {
            Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits).negate();
            for (String layout : new String[] {"empty", "solid", "wall", "checker"}) {
                BlockPos[] positions = new BlockPos[4096];
                int used = 0;
                for (int i = 0; i < 4096; ++i) {
                    int x = i & 15, y = i >>> 8, z = (i >>> 4) & 15;
                    if (layout.equals("solid") || layout.equals("wall") && x == 8
                            || layout.equals("checker") && ((x + y + z) & 1) == 0) {
                        positions[used++] = new BlockPos(base.addSaturated(x), y, base.addSaturated(z));
                    }
                }
                int count = used;
                ClientHotspotPerformanceProbe.measure("visibility build+resolve bits=" + bits + " layout=" + layout, 32, () -> {
                    long sum = 0;
                    for (int repeat = 0; repeat < 32; ++repeat) {
                        VisGraph graph = new VisGraph();
                        for (int i = 0; i < count; ++i) graph.setOpaque(positions[i]);
                        VisibilitySet result = graph.resolve();
                        for (Direction from : directions) for (Direction to : directions) {
                            if (result.visibilityBetween(from, to)) ++sum;
                        }
                    }
                    return sum;
                });
            }
        }
    }
}
