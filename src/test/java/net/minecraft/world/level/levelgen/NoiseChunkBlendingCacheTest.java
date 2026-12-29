package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class NoiseChunkBlendingCacheTest {
    @Test
    void blendingCacheHandlesFirstUseHitsAndFullWidthMisses() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var unsafe = (Unsafe) field.get(null);
        NoiseChunk chunk = (NoiseChunk) unsafe.allocateInstance(NoiseChunk.class);
        Field blender = NoiseChunk.class.getDeclaredField("blender");
        blender.setAccessible(true);
        blender.set(chunk, Blender.empty());

        Int1088 x = Int1088.of(1234, 7), z = Int1088.of(-5678, -8);
        var first = chunk.getOrComputeBlendingOutput(x, z);
        assertNotNull(first);
        assertSame(first, chunk.getOrComputeBlendingOutput(x, z));
        var next = chunk.getOrComputeBlendingOutput(Int1088.of(1234, 8), z);
        assertNotSame(first, next);
        assertSame(next, chunk.getOrComputeBlendingOutput(Int1088.of(1234, 8), z));
        var narrow = chunk.getOrComputeBlendingOutput(Int1088.fromLong(1234), Int1088.fromLong(-5678));
        assertNotSame(next, narrow);
        assertSame(narrow, chunk.getOrComputeBlendingOutput(Int1088.fromLong(1234), Int1088.fromLong(-5678)));
    }
}
