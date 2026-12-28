package net.minecraft.world.level.lighting;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.material.FluidState;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

class LightStateCacheTest {
    @Test
    void cachedStatesUseExactSnapshotsAndExpireAfterEveryUpdate() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        int[] reads = {0};
        BlockState[] current = {Blocks.STONE.defaultBlockState()};
        BlockGetter blocks =
                new BlockGetter() {
                    public BlockEntity getBlockEntity(BlockPos pos) {
                        return null;
                    }

                    public BlockState getBlockState(BlockPos pos) {
                        ++reads[0];
                        return current[0];
                    }

                    public FluidState getFluidState(BlockPos pos) {
                        return current[0].getFluidState();
                    }

                    public int getMinBuildHeight() {
                        return -64;
                    }

                    public int getHeight() {
                        return 384;
                    }
                };
        LightChunkGetter source =
                new LightChunkGetter() {
                    public BlockGetter getChunkForLighting(Int1088 x, Int1088 z) {
                        return blocks;
                    }

                    public BlockGetter getLevel() {
                        return blocks;
                    }
                };
        var engine = new Probe(source);
        // Exercise the synchronous-update scope without introducing any graph work.
        Field scope = LayerLightEngine.class.getDeclaredField("cacheChunks");
        scope.setAccessible(true);
        for (int bits : new int[] {0, 160, 1024}) {
            Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            BlockPos a = new BlockPos(base, 0, base.negate());
            BlockPos b = a.east();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            scope.setBoolean(engine, true);
            int before = reads[0];
            for (int i = 0; i < 1000; ++i) {
                engine.getStateAndOpacity(cursor.set(a), null);
                engine.getStateAndOpacity(cursor.set(b), null);
            }
            assertEquals(2, reads[0] - before, "two snapshots must replace 2000 block lookups");
            // Equal low words at another full-width coordinate must miss.
            engine.getStateAndOpacity(cursor.set(base.xor(Int1088.ONE.shiftLeftSaturated(512)), 0, base.negate()), null);
            assertEquals(3, reads[0] - before);
            engine.runUpdates(0, false, true);
            current[0] = Blocks.WATER.defaultBlockState();
            before = reads[0];
            engine.getStateAndOpacity(a, null);
            engine.getStateAndOpacity(a, null);
            assertEquals(2, reads[0] - before, "outside update scope, block changes must remain visible");
            current[0] = Blocks.STONE.defaultBlockState();
        }
    }

    private static final class Probe extends LayerLightEngine<BlockLightSectionStorage.BlockDataLayerStorageMap, BlockLightSectionStorage> {
        Probe(LightChunkGetter source) {
            super(source, LightLayer.BLOCK, new BlockLightSectionStorage(source));
        }

        protected int getComputedLevel(BlockPos pos, BlockPos excluded, int level) {
            return level;
        }

        protected int computeLevelFromNeighbor(BlockPos from, BlockPos to, int level) {
            return level;
        }
    }
}
