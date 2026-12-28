package net.minecraft.world.level;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;

import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;

class BlockToChunkKeyTest {
    private static volatile ChunkPos escaped;

    private static ChunkPos oracle(BlockPos block) {
        return new ChunkPos(block.getX().shiftRight(4), block.getZ().shiftRight(4));
    }

    @Test
    void keysMatchIndependentConstructionAtEveryLimbBoundary() {
        for (int bit = 0; bit < Int1088.SIGN_BIT; bit += 1) {
            Int1088 base = Int1088.ONE.shiftLeftSaturated(bit);
            for (Int1088 x : List.of(base, base.negate(), base.subtractSaturated(Int1088.ONE))) {
                BlockPos block = new BlockPos(x, 64, x.negate());
                for (BlockPos pos : List.of(block, block.mutable())) {
                    ChunkPos expected = oracle(pos);
                    assertEquals(expected, new ChunkPos(pos));
                    assertEquals(expected.hashCode(), new ChunkPos(pos).hashCode());
                    assertEquals(expected, pos.chunkPosition());
                    assertSame(pos.chunkPosition(), pos.chunkPosition());
                }
            }
        }
        for (Int1088 x : List.of(Int1088.MIN, Int1088.MAX)) {
            BlockPos pos = new BlockPos(x, 0, x);
            assertEquals(oracle(pos), new ChunkPos(pos));
            assertEquals(oracle(pos), new ChunkPos(pos.mutable()));
        }
    }

    @Test
    void mutableWritersInvalidateSnapshotsWithoutChangingStoredKeys() {
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        BlockPos origin = new BlockPos(wide, 64, wide.negate());
        List<Consumer<BlockPos.MutableBlockPos>> writers =
                List.of(
                        p -> p.setX(31L),
                        p -> p.setZ(-17L),
                        p -> p.setX(wide.negate()),
                        p -> p.setZ(wide),
                        p -> p.set(32L, 1, -33L),
                        p -> p.set(origin.offset(32L, 0, -32L)),
                        p -> p.set(wide.negate(), 0, wide),
                        p -> p.setWithOffset(p, Direction.WEST),
                        p -> p.setWithOffset(origin, Direction.NORTH),
                        p -> p.setWithOffset(p, 32L, 1, -32L),
                        p -> p.setWithOffset(p, new BlockPos(wide, 0, wide)),
                        p -> p.move(Direction.EAST, 32),
                        p -> p.move(32, 0, -32),
                        p -> p.clamp(Direction.Axis.X, -32, 32),
                        p -> p.setY(100));
        for (Consumer<BlockPos.MutableBlockPos> writer : writers) {
            BlockPos.MutableBlockPos pos = origin.mutable();
            ChunkPos old = pos.chunkPosition();
            HashMap<ChunkPos, Integer> map = new HashMap<>();
            map.put(old, 1);
            writer.accept(pos);
            ChunkPos expected = oracle(pos);
            assertEquals(expected, pos.chunkPosition());
            assertEquals(expected, new ChunkPos(pos));
            assertEquals(expected.hashCode(), new ChunkPos(pos).hashCode());
            assertEquals(oracle(origin), old);
            assertEquals(1, map.get(oracle(origin)));
        }
        for (BlockPos pos : BlockPos.betweenClosed(wide.subtractSaturated(Int1088.ONE), 0, wide, wide.addSaturated(Int1088.ONE), 1, wide)) {
            assertEquals(oracle(pos), pos.chunkPosition());
        }
    }

    @Test
    void offsetLookupMatchesSaturatingFullWidthOracle() {
        ChunkPosMap<Integer> map = new ChunkPosMap<>();
        for (Int1088 x : List.of(Int1088.fromLong(-1), Int1088.fromLong(Long.MAX_VALUE), Int1088.fromLong(Long.MIN_VALUE), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX)) {
            for (long delta : new long[] {Long.MIN_VALUE, -4096L, -1L, 0L, 1L, 4096L, Long.MAX_VALUE}) {
                BlockPos block = new BlockPos(x, 64, x);
                ChunkPos expected = oracle(block.offset(delta, 0, delta));
                map.clear();
                assertNull(map.getContaining(block, delta, delta));
                map.put(expected, Integer.valueOf(7));
                assertEquals(7, map.getContaining(block, delta, delta));
                assertEquals(7, map.getContaining(block.mutable(), delta, delta));
                assertEquals(7, map.getContaining(block.offset(delta, 0, delta)));
            }
        }
    }

    @Test
    void repeatedConversionsAllocateOnlyTheEscapingKey() {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        for (BlockPos block : List.of(new BlockPos(-33L, 64, 65L), new BlockPos(wide, 64, wide.negate()))) {
            for (BlockPos pos : List.of(block, block.mutable())) {
                for (int i = 0; i < 100000; ++i) escaped = new ChunkPos(pos);
                long thread = Thread.currentThread().getId();
                long before = bean.getThreadAllocatedBytes(thread);
                for (int i = 0; i < 100000; ++i) escaped = new ChunkPos(pos);
                long bytes = bean.getThreadAllocatedBytes(thread) - before;
                assertTrue(bytes <= 4801024L, "conversion allocated " + bytes + " bytes");
                before = bean.getThreadAllocatedBytes(thread);
                for (int i = 0; i < 100000; ++i) escaped = pos.chunkPosition();
                bytes = bean.getThreadAllocatedBytes(thread) - before;
                assertTrue(bytes < 1024L, "cached key allocated " + bytes + " bytes");
            }
        }
    }
}
