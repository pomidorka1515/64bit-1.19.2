package net.minecraft.client.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

class WeatherColumnCacheTest {
    private final WeatherColumnCache cache = new WeatherColumnCache();

    @Test
    void stationaryAndHorizontalStepsOnlySampleEnteringColumns() {
        move(-1, 70, 31, 10);
        assertEquals(rect(-11, 9, 21, 41), drain());
        move(-1, 70, 31, 10);
        assertEquals(Set.of(), drain());
        move(0, 70, 31, 10);
        assertEquals(rect(10, 10, 21, 41), drain());
        move(-1, 70, 32, 10);
        Set<Integer> entering = rect(-11, -11, 22, 42);
        entering.addAll(rect(-10, 9, 42, 42));
        assertEquals(41, entering.size());
        assertEquals(entering, drain());
        move(-1, 70, 31, 10);
        assertEquals(rect(-11, 9, 21, 21), drain());
    }

    @Test
    void verticalMovementRadiusChangesAndAliasingTeleportsRefillTheActiveWindow() {
        move(0, 0, 0, 10);
        drain();
        move(0, 1, 0, 10);
        assertEquals(441, drain().size());
        move(0, 1, 0, 5);
        assertEquals(121, drain().size());
        move(32, 1, 32, 5);
        assertEquals(121, drain().size());
        this.cache.moveTo(Int1088.of(32, 1), 1, Int1088.of(32, 1), 5);
        assertEquals(121, drain().size());
        this.cache.moveTo(Int1088.of(33, 1), 1, Int1088.of(32, 1), 5);
        assertEquals(rect(38, 38, 27, 37), drain());
    }

    @Test
    void multiblockMovesDoNotReuseWrappedSlotsOutsideTheWorldSpaceOverlap() {
        move(0, 60, 0, 10);
        drain();
        move(19, 60, -19, 10);
        Set<Integer> expected = rect(9, 29, -29, -9);
        expected.removeAll(rect(9, 10, -10, -9));
        assertEquals(expected, drain());

        for (int center = 0; center < 32; ++center) {
            for (int offset = -10; offset <= 10; ++offset) {
                assertEquals(offset, WeatherColumnCache.offset((center + offset) & 31, center, 10));
            }
        }
    }

    @Test
    void dirtyColumnsFollowTheOverlapAndChunkUpdatesIncludeTheBiomeBorder() {
        move(0, 60, 0, 5);
        drain();
        this.cache.invalidateColumn(Int1088.fromLong(-5), Int1088.fromLong(0));
        this.cache.invalidateColumn(Int1088.fromLong(0), Int1088.fromLong(0));
        this.cache.invalidateColumn(Int1088.of(1, 1), Int1088.ZERO);
        move(1, 60, 0, 5);
        Set<Integer> expected = rect(6, 6, -5, 5);
        expected.add(0);
        assertEquals(expected, drain());

        move(8, 60, 8, 10);
        drain();
        this.cache.invalidateChunk(new ChunkPos(1, 1), 2);
        assertEquals(rect(14, 18, 14, 18), drain());
        this.cache.invalidateChunk(new ChunkPos(1, 1), 0);
        assertEquals(rect(16, 18, 16, 18), drain());
        this.cache.invalidateAtViewEdge(Int1088.ZERO, Int1088.ZERO, 5);
        move(8, 60, 8, 10);
        assertEquals(Set.of(), drain());
        this.cache.invalidateAtViewEdge(Int1088.ZERO, Int1088.ZERO, 0);
        move(8, 60, 8, 10);
        assertEquals(441, drain().size());
    }

    private void move(long x, int y, long z, int radius) {
        this.cache.moveTo(Int1088.fromLong(x), y, Int1088.fromLong(z), radius);
    }

    private Set<Integer> drain() {
        Set<Integer> result = new HashSet<>();
        for (int z = 0; z < 32; ++z) {
            for (int row = this.cache.takeRow(z); row != 0; row &= row - 1) {
                result.add(z * 32 + Integer.numberOfTrailingZeros(row));
            }
        }
        return result;
    }

    private static Set<Integer> rect(int minX, int maxX, int minZ, int maxZ) {
        Set<Integer> slots = new HashSet<>();
        for (int z = minZ; z <= maxZ; ++z) {
            for (int x = minX; x <= maxX; ++x) slots.add((z & 31) * 32 + (x & 31));
        }
        return slots;
    }
}
