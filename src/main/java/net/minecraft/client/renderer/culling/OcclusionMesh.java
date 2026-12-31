package net.minecraft.client.renderer.culling;

import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Greedily merged, opaque rectangles taken from the actual solid-layer mesh. */
@OnlyIn(Dist.CLIENT)
public final class OcclusionMesh {
    public static final OcclusionMesh EMPTY = new OcclusionMesh(new int[0]);
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);
    final int[] rectangles;

    private OcclusionMesh(int[] rectangles) {
        this.rectangles = rectangles;
    }

    private static final class Scratch {
        final int[] rows = new int[6 * 17 * 16];
        int[] rectangles = new int[256];
    }

    /** Positions are the first three floats of each BLOCK vertex. Run before upload releases it. */
    public static OcclusionMesh build(ByteBuffer vertices, int vertexCount, int stride) {
        Scratch scratch = SCRATCH.get();
        int[] rows = scratch.rows;
        // Greedy extraction consumes every occupied row before returning, so
        // the thread-local grid is already empty on the next build.
        long planesLow = 0, planesHigh = 0;
        for (int vertex = 0; vertex + 3 < vertexCount; vertex += 4) {
            int a = vertex * stride, b = a + stride, c = b + stride, d = c + stride;
            float x0 = vertices.getFloat(a), y0 = vertices.getFloat(a + 4), z0 = vertices.getFloat(a + 8);
            float x1 = vertices.getFloat(b), y1 = vertices.getFloat(b + 4), z1 = vertices.getFloat(b + 8);
            float x2 = vertices.getFloat(c), y2 = vertices.getFloat(c + 4), z2 = vertices.getFloat(c + 8);
            float x3 = vertices.getFloat(d), y3 = vertices.getFloat(d + 4), z3 = vertices.getFloat(d + 8);
            int axis;
            float plane, u0, v0, u1, v1, u2, v2, u3, v3;
            if (x0 == x1 && x0 == x2 && x0 == x3) {
                axis = 0; plane = x0;
                u0 = y0; v0 = z0; u1 = y1; v1 = z1; u2 = y2; v2 = z2; u3 = y3; v3 = z3;
            } else if (y0 == y1 && y0 == y2 && y0 == y3) {
                axis = 1; plane = y0;
                u0 = z0; v0 = x0; u1 = z1; v1 = x1; u2 = z2; v2 = x2; u3 = z3; v3 = x3;
            } else if (z0 == z1 && z0 == z2 && z0 == z3) {
                axis = 2; plane = z0;
                u0 = x0; v0 = y0; u1 = x1; v1 = y1; u2 = x2; v2 = y2; u3 = x3; v3 = y3;
            } else {
                continue;
            }
            // Opposite edges must follow the two local axes. This validates the
            // perimeter directly, including winding, without classifying four
            // corners and testing two triangle normals for every solid quad.
            if (!(u0 == u1 && u2 == u3 && v0 == v3 && v1 == v2
                    || u0 == u3 && u1 == u2 && v0 == v1 && v2 == v3)) continue;
            // Only exact integral rectangles qualify. Partial models and displaced
            // geometry can safely fail to occlude; rounding them could hide terrain.
            float minU = Math.min(u0, u2), maxU = Math.max(u0, u2);
            float minV = Math.min(v0, v2), maxV = Math.max(v0, v2);
            if (!integral(plane) || !integral(minU) || !integral(maxU) || !integral(minV) || !integral(maxV)
                    || !(minU < maxU && minV < maxV)) continue;
            float normal = (u1 - u0) * (v2 - v1) - (v1 - v0) * (u2 - u1);
            int face = axis * 2 + (normal > 0 ? 1 : 0);
            int facePlane = face * 17 + (int) plane;
            if (facePlane < 64) planesLow |= 1L << facePlane;
            else planesHigh |= 1L << (facePlane - 64);
            int start = facePlane * 16;
            int mask = ((1 << (int) maxU) - 1) ^ ((1 << (int) minU) - 1);
            for (int v = (int) minV; v < (int) maxV; ++v) rows[start + v] |= mask;
        }
        int count = 0;
        // Visit only occupied planes, in the same face/plane order as before.
        while (planesLow != 0 || planesHigh != 0) {
            int facePlane;
            if (planesLow != 0) {
                facePlane = Long.numberOfTrailingZeros(planesLow);
                planesLow &= planesLow - 1;
            } else {
                facePlane = 64 + Long.numberOfTrailingZeros(planesHigh);
                planesHigh &= planesHigh - 1;
            }
            int face = facePlane / 17, plane = facePlane % 17;
            int start = facePlane * 16;
            for (int v = 0; v < 16; ++v) {
                while (rows[start + v] != 0) {
                    int u = Integer.numberOfTrailingZeros(rows[start + v]);
                    int endU = Math.min(16, u + Integer.numberOfTrailingZeros(~(rows[start + v] >>> u)));
                    int mask = ((1 << endU) - 1) ^ ((1 << u) - 1);
                    int endV = v + 1;
                    while (endV < 16 && (rows[start + endV] & mask) == mask) ++endV;
                    for (int row = v; row < endV; ++row) rows[start + row] &= ~mask;
                    if (count == scratch.rectangles.length) scratch.rectangles = Arrays.copyOf(scratch.rectangles, count * 2);
                    scratch.rectangles[count++] = plane | u << 5 | v << 10 | endU << 15 | endV << 20 | face << 25;
                }
            }
        }
        return count == 0 ? EMPTY : new OcclusionMesh(Arrays.copyOf(scratch.rectangles, count));
    }

    private static boolean integral(float value) {
        return value >= 0 && value <= 16 && value == (int) value;
    }
}
