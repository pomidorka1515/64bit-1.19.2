package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DirectionNormalTest {
    @Test
    void primitiveNormalsMatchObjectLookupIncludingNonUnitInputs() {
        int[] values = {Integer.MIN_VALUE, -2, -1, 0, 1, 2, Integer.MAX_VALUE};
        for (int x : values)
            for (int y : values)
                for (int z : values) assertSame(Direction.fromNormal(new BlockPos(x, y, z)), Direction.fromNormal(x, y, z));
    }
}
