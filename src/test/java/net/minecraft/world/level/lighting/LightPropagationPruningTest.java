package net.minecraft.world.level.lighting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.chunk.LightChunkGetter;
import org.junit.jupiter.api.Test;

class LightPropagationPruningTest {
    @Test
    void skyLowerBoundPreservesOnlyDirectUnattenuatedDownwardLight() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var source = new LightChunkGetter() {
            public BlockGetter getChunkForLighting(Int1088 x, Int1088 z) {
                return EmptyBlockGetter.INSTANCE;
            }
            public BlockGetter getLevel() {
                return EmptyBlockGetter.INSTANCE;
            }
        };
        SkyLightEngine engine = new SkyLightEngine(source);
        for (int bits : new int[] {0, 160, 1024}) {
            var x = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            var from = new BlockPos(x, 32, x.negate());
            for (var direction : Direction.values()) {
                var to = from.relative(direction);
                for (int level = 0; level < 15; ++level) {
                    int expected = direction == Direction.DOWN && level == 0 ? 0 : level + 1;
                    assertEquals(expected, engine.minimumLevelFromNeighbor(from, to, level));
                    assertEquals(expected, engine.computeLevelFromNeighbor(from, to, level));
                }
            }
            assertEquals(0, engine.minimumLevelFromNeighbor(from, from.below(48), 0));
        }
    }

    @Test
    void opaqueDecreasingEdgesDoNotReadStorageOrEnqueue() {
        Graph graph = new Graph();
        for (int i = 0; i < 10000; ++i) graph.neighbor(15, true);
        assertEquals(0, graph.reads);
        assertEquals(0, graph.getQueueSize());
        assertEquals(15, graph.level);
    }

    @Test
    void redundantPendingEdgesKeepTheBestValueAndDoNotReadStorage() {
        Graph graph = new Graph();
        graph.neighbor(8, true);
        int reads = graph.reads;
        for (int i = 0; i < 10000; ++i) graph.neighbor(8 + i % 7, true);
        assertEquals(reads, graph.reads);
        assertEquals(1, graph.getQueueSize());
        graph.neighbor(3, true);
        graph.runUpdates(Integer.MAX_VALUE);
        assertEquals(3, graph.level);
        assertEquals(0, graph.getQueueSize());
        // Increasing/retraction edges must still run the full recomputation path.
        graph.neighbor(3, false);
        graph.runUpdates(Integer.MAX_VALUE);
        assertEquals(15, graph.level);
    }

    private static final class Graph extends DynamicGraphMinFixedPoint<Integer> {
        int level = 15;
        int reads;

        Graph() {
            super(16, 16, 16);
        }
        void neighbor(int proposed, boolean decreasing) {
            checkNeighbor(0, 1, proposed, decreasing);
        }
        protected boolean isSource(Integer pos) {
            return pos == 0;
        }
        protected int getComputedLevel(Integer pos, Integer excluded, int level) {
            return level;
        }
        protected void checkNeighborsAfterUpdate(Integer pos, int level, boolean decreasing) {}
        protected int getLevel(Integer pos) {
            ++reads;
            return level;
        }
        protected void setLevel(Integer pos, int level) {
            this.level = level;
        }
        protected int computeLevelFromNeighbor(Integer from, Integer to, int level) {
            return level;
        }
        protected int minimumLevelFromNeighbor(Integer from, Integer to, int level) {
            return level;
        }
    }
}
