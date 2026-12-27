package net.minecraft.world.level;

import java.lang.reflect.Field;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityLoadingTestLevel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RandomBlockPositionTest {
    @Test
    void wideSamplingMatchesLegacySequenceWithoutIntermediatePositions() throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        ServerLevel level = EntityLoadingTestLevel.create();
        Field random = Level.class.getDeclaredField("randValue");
        random.setAccessible(true);
        int seed = 0x12345678;
        random.setInt(level, seed);
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE),
                Int1088.fromLong(Long.MIN_VALUE), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            for (int mask : new int[] {0, 15, 31, 255}) {
                for (int n = 0; n < 1000; ++n) {
                    seed = seed * 3 + 1013904223;
                    int bits = seed >> 2;
                    BlockPos expected = new BlockPos(base.addSaturated(bits & 15), -64 + (bits >> 16 & mask),
                            base.addSaturated(bits >> 8 & 15));
                    BlockPos actual = level.getBlockRandomPos(base, -64, base, mask);
                    assertEquals(expected, actual);
                    assertFalse(actual instanceof BlockPos.MutableBlockPos);
                    assertEquals(seed, random.getInt(level));
                }
            }
        }
    }
}
