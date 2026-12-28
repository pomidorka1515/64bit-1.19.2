package net.minecraft.client.renderer.chunk;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class VisGraph {
    private static final int SIZE = 4096;
    private static final int MASK = 15;
    // Resolves are synchronous and do not call out to other graphs. Reuse scratch per
    // worker, not per graph/component: section rebuilds create a fresh graph each time.
    private static final ThreadLocal<int[]> QUEUE = ThreadLocal.withInitial(() -> new int[SIZE]);
    private static final int[] FACE_MASKS =
            Util.make(
                    new int[SIZE],
                    masks -> {
                        for (int index = 0; index < SIZE; ++index) {
                            int x = index & MASK, y = index >>> 8, z = index >>> 4 & MASK;
                            if (x == 0) masks[index] |= 1 << Direction.WEST.ordinal();
                            if (x == MASK) masks[index] |= 1 << Direction.EAST.ordinal();
                            if (y == 0) masks[index] |= 1 << Direction.DOWN.ordinal();
                            if (y == MASK) masks[index] |= 1 << Direction.UP.ordinal();
                            if (z == 0) masks[index] |= 1 << Direction.NORTH.ordinal();
                            if (z == MASK) masks[index] |= 1 << Direction.SOUTH.ordinal();
                        }
                    });
    private static final int[] INDEX_OF_EDGES =
            Util.make(
                    new int[1352],
                    edges -> {
                        int count = 0;
                        for (int index = 0; index < SIZE; ++index) {
                            if (FACE_MASKS[index] != 0) edges[count++] = index;
                        }
                    });
    // Opaque and visited cells share the same section-local bitset.
    private final long[] occupied = new long[SIZE / Long.SIZE];
    private int empty = SIZE;

    public void setOpaque(BlockPos pPos) {
        int index = (int) (pPos.xLow() & MASK) | (pPos.getY() & MASK) << 8 | (int) (pPos.zLow() & MASK) << 4;
        this.setOpaque(index);
    }

    /** Marks a packed section-local index (x | z << 4 | y << 8), in 0..4095. */
    public void setOpaque(int index) {
        this.occupied[index >>> 6] |= 1L << index;
        --this.empty;
    }

    public VisibilitySet resolve() {
        VisibilitySet visibility = new VisibilitySet();
        if (SIZE - this.empty < 256) {
            visibility.setAll(true);
        } else if (this.empty != 0) {
            int[] queue = QUEUE.get();
            for (int index : INDEX_OF_EDGES) {
                if (this.visit(index)) visibility.add(this.floodFill(index, queue));
            }
        }
        return visibility;
    }

    /** Marks before enqueuing, so a cell enters the ring at most once. */
    private boolean visit(int index) {
        int word = index >>> 6;
        long bit = 1L << index;
        long previous = this.occupied[word];
        if ((previous & bit) != 0) return false;
        this.occupied[word] = previous | bit;
        return true;
    }

    private int floodFill(int start, int[] queue) {
        int head = 0, tail = 1, faces = 0;
        queue[0] = start;
        while (head != tail) {
            int index = queue[head++ & (SIZE - 1)];
            faces |= FACE_MASKS[index];
            // Local nibble bounds prevent wrapping across section faces. Monotonic
            // counters distinguish a full ring from empty without a separate size.
            if ((index & 0xf00) != 0 && this.visit(index - 256)) queue[tail++ & (SIZE - 1)] = index - 256;
            if ((index & 0xf00) != 0xf00 && this.visit(index + 256)) queue[tail++ & (SIZE - 1)] = index + 256;
            if ((index & 0xf0) != 0 && this.visit(index - 16)) queue[tail++ & (SIZE - 1)] = index - 16;
            if ((index & 0xf0) != 0xf0 && this.visit(index + 16)) queue[tail++ & (SIZE - 1)] = index + 16;
            if ((index & MASK) != 0 && this.visit(index - 1)) queue[tail++ & (SIZE - 1)] = index - 1;
            if ((index & MASK) != MASK && this.visit(index + 1)) queue[tail++ & (SIZE - 1)] = index + 1;
        }
        return faces;
    }
}
