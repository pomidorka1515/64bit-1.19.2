package net.minecraft.client.renderer;

import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;

/** Tracks the dirty columns of one camera-height slice in a 32 x 32 torus. */
final class WeatherColumnCache {
    static final int SIZE = 32;
    static final int MASK = SIZE - 1;
    private final int[] dirtyRows = new int[SIZE];
    @Nullable private Int1088 baseX;
    @Nullable private Int1088 baseZ;
    private int baseY;
    private int radius;

    void moveTo(Int1088 x, int y, Int1088 z, int radius) {
        if (x.equals(this.baseX) && z.equals(this.baseZ) && y == this.baseY && radius == this.radius) return;
        int diameter = radius * 2 + 1;
        int startX = slot(x) - radius;
        int startZ = slot(z) - radius;
        int wholeRow = mask(startX, diameter);
        long dx = diameter;
        long dz = diameter;
        if (this.baseX != null && this.baseZ != null && y == this.baseY && radius == this.radius) {
            dx = WorldBounds.signedDifferenceAsLong(x, this.baseX);
            dz = WorldBounds.signedDifferenceAsLong(z, this.baseZ);
        }

        if (dx <= -diameter || dx >= diameter || dz <= -diameter || dz >= diameter) {
            Arrays.fill(this.dirtyRows, 0);
            for (int row = 0; row < diameter; ++row) this.dirtyRows[(startZ + row) & MASK] = wholeRow;
        } else {
            int enteringX = dx < 0 ? mask(startX, -(int) dx) : mask(startX + diameter - (int) dx, (int) dx);
            for (int row = 0; row < diameter; ++row) {
                boolean enteringZ = row + dz < 0 || row + dz >= diameter;
                int index = (startZ + row) & MASK;
                this.dirtyRows[index] = (this.dirtyRows[index] & wholeRow) | (enteringZ ? wholeRow : enteringX);
            }
            for (int row = diameter; row < SIZE; ++row) this.dirtyRows[(startZ + row) & MASK] = 0;
        }
        this.baseX = x;
        this.baseY = y;
        this.baseZ = z;
        this.radius = radius;
    }

    void invalidate() {
        this.baseX = null;
        this.baseZ = null;
    }

    void invalidateColumn(Int1088 x, Int1088 z) {
        if (this.baseX == null || this.baseZ == null) return;
        long dx = WorldBounds.signedDifferenceAsLong(x, this.baseX);
        long dz = WorldBounds.signedDifferenceAsLong(z, this.baseZ);
        if (dx >= -this.radius && dx <= this.radius && dz >= -this.radius && dz <= this.radius) {
            this.dirtyRows[slot(z)] |= 1 << slot(x);
        }
    }

    void invalidateChunk(ChunkPos chunk, int border) {
        if (this.baseX == null || this.baseZ == null) return;
        long dx = WorldBounds.signedDifferenceAsLong(chunk.getMinBlockX(), this.baseX);
        long dz = WorldBounds.signedDifferenceAsLong(chunk.getMinBlockZ(), this.baseZ);
        int extent = 15 + border;
        if (dx < -this.radius - extent || dx > this.radius + border
                || dz < -this.radius - extent || dz > this.radius + border) return;
        int firstX = Math.max(-this.radius, (int) dx - border);
        int lastX = Math.min(this.radius, (int) dx + extent);
        int firstZ = Math.max(-this.radius, (int) dz - border);
        int lastZ = Math.min(this.radius, (int) dz + extent);
        int columns = mask(slot(this.baseX) + firstX, lastX - firstX + 1);
        int centerZ = slot(this.baseZ);
        for (int row = firstZ; row <= lastZ; ++row) this.dirtyRows[(centerZ + row) & MASK] |= columns;
    }

    void invalidateAtViewEdge(Int1088 centerX, Int1088 centerZ, int viewRadius) {
        if (this.baseX == null || this.baseZ == null) return;
        // Include adjacent chunks that can supply the zoomed biome sample.
        int border = this.radius + 2;
        long minX = WorldBounds.signedDifferenceAsLong(SectionPos.blockToSectionCoord(WorldBounds.addBlockOffset(this.baseX, -border)), centerX);
        long maxX = WorldBounds.signedDifferenceAsLong(SectionPos.blockToSectionCoord(WorldBounds.addBlockOffset(this.baseX, border)), centerX);
        long minZ = WorldBounds.signedDifferenceAsLong(SectionPos.blockToSectionCoord(WorldBounds.addBlockOffset(this.baseZ, -border)), centerZ);
        long maxZ = WorldBounds.signedDifferenceAsLong(SectionPos.blockToSectionCoord(WorldBounds.addBlockOffset(this.baseZ, border)), centerZ);
        if (minX < -viewRadius || maxX > viewRadius || minZ < -viewRadius || maxZ > viewRadius) this.invalidate();
    }

    int takeRow(int z) {
        int dirty = this.dirtyRows[z];
        this.dirtyRows[z] = 0;
        return dirty;
    }

    static int slot(Int1088 block) {
        return (int) block.lowLimb() & MASK;
    }

    /** Unwrap a texel index into a local offset within the active window. */
    static int offset(int slot, int centerSlot, int radius) {
        return ((slot - centerSlot + radius) & MASK) - radius;
    }

    private static int mask(int start, int count) {
        return Integer.rotateLeft((1 << count) - 1, start);
    }
}
