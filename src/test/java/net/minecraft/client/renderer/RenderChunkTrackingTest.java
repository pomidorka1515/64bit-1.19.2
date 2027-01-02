package net.minecraft.client.renderer;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class RenderChunkTrackingTest {
    @Test
    void movingViewRingInvalidatesOldConnectivityEntries() throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var unsafe = (Unsafe) field.get(null);
        // No GL resources are needed to exercise visibility tracking identity.
        var chunk = (ChunkRenderDispatcher.RenderChunk) unsafe.allocateInstance(ChunkRenderDispatcher.RenderChunk.class);
        var origin = ChunkRenderDispatcher.RenderChunk.class.getDeclaredField("origin");
        origin.setAccessible(true);
        var revision = ChunkRenderDispatcher.RenderChunk.class.getDeclaredField("terrainSlotRevision");
        revision.setAccessible(true);
        origin.set(chunk, new BlockPos(0, 64, 0));
        var oldEntry = new LevelRenderer.RenderChunkInfo(chunk, null, 0);
        assertTrue(oldEntry.currentSlot());
        for (Int1088 base : new Int1088[] {Int1088.fromLong(16), Int1088.ONE.shiftLeftSaturated(160), Int1088.MIN}) {
            origin.set(chunk, new BlockPos(base, 64, base));
            revision.setInt(chunk, revision.getInt(chunk) + 1);
            assertFalse(oldEntry.currentSlot());
            assertTrue(new LevelRenderer.RenderChunkInfo(chunk, null, 1).currentSlot());
        }
    }
}
