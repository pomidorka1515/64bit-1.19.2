package net.minecraft.client.renderer;

import java.util.EnumSet;
import java.util.Random;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;

/** Section rebuild occlusion graph construction plus resolve, not repeated resolve of a mutated graph. */
public final class VisibilityGraphHotspotProbe {
    public static void main(String[] args) {
        validate();
        Direction[] directions = Direction.values();
        for (int bits : new int[] {0, 1024}) {
            Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits).negate();
            for (String layout : new String[] {"empty", "solid", "wall", "checker"}) {
                BlockPos[] positions = new BlockPos[4096];
                int used = 0;
                for (int i = 0; i < 4096; ++i) {
                    int x = i & 15, y = i >>> 8, z = (i >>> 4) & 15;
                    if (layout.equals("solid") || layout.equals("wall") && x == 8 || layout.equals("checker") && ((x + y + z) & 1) == 0) {
                        positions[used++] = new BlockPos(base.addSaturated(x), y, base.addSaturated(z));
                    }
                }
                int count = used;
                ClientHotspotPerformanceProbe.measure(
                        "visibility build+resolve bits=" + bits + " layout=" + layout,
                        32,
                        () -> {
                            long sum = 0;
                            for (int repeat = 0; repeat < 32; ++repeat) {
                                VisGraph graph = new VisGraph();
                                for (int i = 0; i < count; ++i) graph.setOpaque(positions[i]);
                                VisibilitySet result = graph.resolve();
                                for (Direction from : directions)
                                    for (Direction to : directions) {
                                        if (result.visibilityBetween(from, to))
                                            ++sum;
                                    }
                            }
                            return sum;
                        });
                // Same positions through the mutable path used by section compilation. This
                // catches accidental full-width coordinate materialization in setOpaque.
                BlockPos.MutableBlockPos[] mutablePositions = new BlockPos.MutableBlockPos[count];
                int[] indices = new int[count];
                for (int i = 0; i < count; ++i) {
                    mutablePositions[i] = positions[i].mutable();
                    indices[i] = (int) (positions[i].xLow() & 15) | (positions[i].getY() & 15) << 8 | (int) (positions[i].zLow() & 15) << 4;
                }
                for (boolean local : new boolean[] {false, true}) {
                    ClientHotspotPerformanceProbe.measure(
                            "visibility " + (local ? "local" : "mutable") + " build+resolve bits=" + bits + " layout=" + layout,
                            32,
                            () -> {
                                long sum = 0;
                                for (int repeat = 0; repeat < 32; ++repeat) {
                                    VisGraph graph = new VisGraph();
                                    for (int i = 0; i < count; ++i) {
                                        if (local)
                                            graph.setOpaque(indices[i]);
                                        else
                                            graph.setOpaque(mutablePositions[i]);
                                    }
                                    VisibilitySet result = graph.resolve();
                                    for (Direction from : directions)
                                        for (Direction to : directions) {
                                            if (result.visibilityBetween(from, to))
                                                ++sum;
                                        }
                                }
                                return sum;
                            });
                }
            }
        }
    }

    /** Independent coordinate-based reference, outside all timed loops. */
    private static VisibilitySet reference(boolean[] opaque) {
        VisibilitySet result = new VisibilitySet();
        int count = 0;
        for (boolean cell : opaque)
            if (cell)
                ++count;
        if (count < 256) {
            result.setAll(true);
            return result;
        }
        boolean[] visited = opaque.clone();
        int[] queue = new int[4096];
        for (int start = 0; start < 4096; ++start) {
            int sx = start & 15, sy = start >>> 8, sz = start >>> 4 & 15;
            if (visited[start] || sx != 0 && sx != 15 && sy != 0 && sy != 15 && sz != 0 && sz != 15)
                continue;
            EnumSet<Direction> faces = EnumSet.noneOf(Direction.class);
            int head = 0, tail = 1;
            queue[0] = start;
            visited[start] = true;
            while (head < tail) {
                int index = queue[head++];
                int x = index & 15, y = index >>> 8, z = index >>> 4 & 15;
                for (Direction direction : Direction.values()) {
                    int nx = x + (int) direction.getStepX(), ny = y + direction.getStepY(), nz = z + (int) direction.getStepZ();
                    if (nx < 0 || nx > 15 || ny < 0 || ny > 15 || nz < 0 || nz > 15) {
                        faces.add(direction);
                    } else {
                        int next = nx | ny << 8 | nz << 4;
                        if (!visited[next]) {
                            visited[next] = true;
                            queue[tail++] = next;
                        }
                    }
                }
            }
            result.add(faces);
        }
        return result;
    }

    private static void validate() {
        Random random = new Random(0x51b171L);
        Direction[] directions = Direction.values();
        // Guard the iterator-order assumption used by the production rebuild loop.
        for (Int1088 base : new Int1088[] {Int1088.fromLong(-32), Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
            BlockPos origin = new BlockPos(base, -32, base);
            int ordinal = 0;
            for (BlockPos position : BlockPos.betweenClosed(origin, origin.offset(15, 15, 15))) {
                int index = (ordinal & 15) | (ordinal & 240) << 4 | (ordinal >>> 8) << 4;
                int expected = (int) (position.xLow() & 15) | (position.getY() & 15) << 8 | (int) (position.zLow() & 15) << 4;
                if (index != expected)
                    throw new AssertionError("Section iteration order at " + ordinal);
                ++ordinal;
            }
            if (ordinal != 4096)
                throw new AssertionError("Section iteration size");
        }
        int checked = 0;
        for (int fixture = 0; fixture < 80; ++fixture) {
            boolean[] opaque = new boolean[4096];
            for (int index = 0; index < opaque.length; ++index) {
                int x = index & 15, y = index >>> 8, z = index >>> 4 & 15;
                opaque[index] =
                        switch (fixture) {
                            case 0 -> false;
                            case 1 -> true;
                            case 2 -> x == 8;
                            case 3 -> y == 8;
                            case 4 -> z == 8;
                            case 5 -> ((x + y + z) & 1) == 0;
                            case 6 -> x == 0 || x == 15 || y == 0 || y == 15 || z == 0 || z == 15;
                            case 7 -> index < 255;
                            case 8 -> index < 256;
                            case 9 -> index != 0;
                            case 10 -> x != 8 || z != 8; // One vertical tunnel.
                            default -> random.nextDouble() < (fixture % 10) / 10.0;
                        };
            }
            VisibilitySet expected = reference(opaque);
            for (int bits : new int[] {0, 160, 1024})
                for (int sign : new int[] {-1, 1}) {
                    Int1088 base = bits == 0 ? Int1088.fromLong(sign * 32L) : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                    for (int mode = 0; mode < 3; ++mode) {
                        VisGraph graph = new VisGraph();
                        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
                        for (int index = 0; index < opaque.length; ++index)
                            if (opaque[index]) {
                                Int1088 x = base.addSaturated(index & 15), z = base.addSaturated(index >>> 4 & 15);
                                int y = (index >>> 8) - 32;
                                if (mode == 2)
                                    graph.setOpaque(index);
                                else
                                    graph.setOpaque(mode == 1 ? cursor.set(x, y, z) : new BlockPos(x, y, z));
                            }
                        VisibilitySet actual = graph.resolve();
                        for (Direction from : directions)
                            for (Direction to : directions) {
                                if (actual.visibilityBetween(from, to) != expected.visibilityBetween(from, to)) {
                                    throw new AssertionError("Visibility mismatch fixture=" + fixture + " bits=" + bits + " sign=" + sign + " mode=" + mode + " " + from + "/" + to);
                                }
                            }
                        ++checked;
                    }
                }
        }
        // Exercise the public mutators as well as graph-produced primitive face masks.
        for (int mask = 0; mask < 64; ++mask) {
            VisibilitySet result = new VisibilitySet();
            EnumSet<Direction> faces = EnumSet.noneOf(Direction.class);
            for (Direction face : directions)
                if ((mask & 1 << face.ordinal()) != 0)
                    faces.add(face);
            result.add(faces);
            for (Direction from : directions)
                for (Direction to : directions) {
                    if (result.visibilityBetween(from, to) != (faces.contains(from) && faces.contains(to))) {
                        throw new AssertionError("VisibilitySet.add mask=" + mask);
                    }
                    result.set(from, to, false);
                    if (result.visibilityBetween(from, to) || result.visibilityBetween(to, from))
                        throw new AssertionError("clear");
                    result.set(from, to, true);
                    if (!result.visibilityBetween(from, to) || !result.visibilityBetween(to, from))
                        throw new AssertionError("set");
                    result.set(from, to, faces.contains(from) && faces.contains(to));
                }
            result.setAll(true);
            result.setAll(false);
            for (Direction from : directions)
                for (Direction to : directions) {
                    if (result.visibilityBetween(from, to))
                        throw new AssertionError("setAll(false)");
                }
        }
        System.out.println("Visibility reference validation passed: " + checked + " section fixtures and 64 face masks");
    }
}
