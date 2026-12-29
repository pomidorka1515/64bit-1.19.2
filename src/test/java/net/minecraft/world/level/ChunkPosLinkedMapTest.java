package net.minecraft.world.level;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Test;

class ChunkPosLinkedMapTest {
    @Test
    void rawProbesSurviveCollisionsRemovalRehashAndClone() {
        ChunkPosLinkedMap<Integer> map = new ChunkPosLinkedMap<>();
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160), WorldBounds.MIN_CHUNK, WorldBounds.MAX_CHUNK.subtract(Int1088.fromLong(1024))}) {
            for (int i = 0; i < 1000; ++i) {
                Int1088 x = base.addSaturated(i), z = base.addSaturated(i / 3);
                map.put(new ChunkPos(x, z), Integer.valueOf(i));
            }
            ChunkPosLinkedMap<Integer> copy = map.clone();
            for (int i = 0; i < 1000; ++i) {
                Int1088 x = base.addSaturated(i), z = base.addSaturated(i / 3);
                long[] xl = new long[Int1088.LIMBS], zl = new long[Int1088.LIMBS];
                x.copyFixed(xl, 0);
                z.copyFixed(zl, 0);
                assertEquals(i, copy.get(x, z));
                assertEquals(i, copy.get(xl, x.limbCount(), zl, z.limbCount()));
                if (x.fitsLong() && z.fitsLong())
                    assertEquals(i, copy.get(x.lowLimb(), z.lowLimb()));
                if ((i & 1) == 0) {
                    assertEquals(i, map.remove(x, z));
                    assertNull(map.remove(x, z));
                }
            }
            assertEquals(copy.keySet().stream().filter(key -> (copy.get(key) & 1) != 0).toList(), map.keySet().stream().toList());
            assertEquals(copy.keySet().stream().toList(), copy.clone().keySet().stream().toList());
            assertNull(copy.get(base.addSaturated(1024), base));
            map.clear();
        }
    }
}
