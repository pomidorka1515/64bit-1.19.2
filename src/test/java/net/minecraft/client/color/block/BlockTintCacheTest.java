package net.minecraft.client.color.block;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

class BlockTintCacheTest {
    @Test
    void cachedLayerFollowsHeightExactChunkAndInvalidation() {
        AtomicInteger samples = new AtomicInteger();
        BlockTintCache cache = new BlockTintCache(pos -> samples.incrementAndGet());
        Int1088 x = Int1088.fromLong(Long.MAX_VALUE), z = Int1088.ONE.shiftLeftSaturated(1024);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, 64, z);
        assertEquals(1, cache.getColor(cursor));
        assertEquals(1, cache.getColor(cursor));
        assertEquals(2, cache.getColor(cursor.setY(65)));
        assertEquals(1, cache.getColor(cursor.setY(64)));
        assertEquals(3, cache.getColor(cursor.setX(x.addSaturated(1))));
        assertEquals(4, cache.getColor(cursor.setX(x.addSaturated(Int1088.ONE.shiftLeftSaturated(128)))));
        assertEquals(1, cache.getColor(cursor.setX(x)));
        cache.invalidateForChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        assertEquals(5, cache.getColor(cursor));
        cache.invalidateAll();
        assertEquals(6, cache.getColor(cursor));
    }
}
