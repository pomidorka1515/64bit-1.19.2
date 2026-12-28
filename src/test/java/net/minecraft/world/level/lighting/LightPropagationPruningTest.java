package net.minecraft.world.level.lighting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LightPropagationPruningTest {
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

        Graph() { super(16, 16, 16); }
        void neighbor(int proposed, boolean decreasing) { checkNeighbor(0, 1, proposed, decreasing); }
        protected boolean isSource(Integer pos) { return pos == 0; }
        protected int getComputedLevel(Integer pos, Integer excluded, int level) { return level; }
        protected void checkNeighborsAfterUpdate(Integer pos, int level, boolean decreasing) {}
        protected int getLevel(Integer pos) { ++reads; return level; }
        protected void setLevel(Integer pos, int level) { this.level = level; }
        protected int computeLevelFromNeighbor(Integer from, Integer to, int level) { return level; }
        protected int minimumLevelFromNeighbor(Integer from, Integer to, int level) { return level; }
    }
}
