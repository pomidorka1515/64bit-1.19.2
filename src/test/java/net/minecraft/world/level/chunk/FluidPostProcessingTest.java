package net.minecraft.world.level.chunk;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.TestFluidTags;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FlowingFluid;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class FluidPostProcessingTest {
    private static TestFluidTags tags;
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        tags = new TestFluidTags();
    }

    @AfterAll
    static void restoreTags() {
        tags.close();
    }

    @Test
    void onlyLiveInteriorPureSourcesCanSkipTheirNoOpTick() {
        for (BlockState source : new BlockState[] {Blocks.WATER.defaultBlockState(), Blocks.LAVA.defaultBlockState()}) {
            LevelChunkSection section = new LevelChunkSection(4, BuiltinRegistries.BIOME);
            section.setBlockState(7, 8, 7, source);
            section.setBlockState(7, 7, 7, source);
            section.setBlockState(6, 8, 7, source);
            section.setBlockState(8, 8, 7, source);
            section.setBlockState(7, 8, 6, source);
            section.setBlockState(7, 8, 8, source);
            assertTrue(LevelChunk.isEnclosedFluidSource(section, source, 7, 8, 7));
            section.setBlockState(7, 7, 7, source.setValue(LiquidBlock.LEVEL, 5));
            assertTrue(LevelChunk.isEnclosedFluidSource(section, source, 7, 8, 7), "Own flowing fluid below is also stable");
            section.setBlockState(8, 8, 7, Blocks.AIR.defaultBlockState());
            assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 7, 8, 7), "Recheck after every earlier postprocess tick");
            section.setBlockState(8, 8, 7, source.setValue(LiquidBlock.LEVEL, 5));
            assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 7, 8, 7), "Flowing side is not a source");
            assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 0, 8, 7));
            assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 15, 8, 7));
            assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 7, 0, 7));
        }
    }

    @Test
    void exposedBottomsMixedLiquidsAndWaterloggedBlocksAlwaysTick() {
        LevelChunkSection section = new LevelChunkSection(4, BuiltinRegistries.BIOME);
        BlockState source = Blocks.WATER.defaultBlockState();
        for (int x = 6; x <= 8; ++x)
            for (int y = 7; y <= 8; ++y)
                for (int z = 6; z <= 8; ++z) section.setBlockState(x, y, z, source);
        section.setBlockState(7, 7, 7, Blocks.AIR.defaultBlockState());
        assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 7, 8, 7));
        section.setBlockState(7, 7, 7, Blocks.LAVA.defaultBlockState());
        assertFalse(LevelChunk.isEnclosedFluidSource(section, source, 7, 8, 7));
        section.setBlockState(7, 7, 7, source);
        assertFalse(LevelChunk.isEnclosedFluidSource(section, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true), 7, 8, 7));
    }

    @Test
    void finalizationSkipsOnlyNoOpsAndExposedBottomStillFallsImmediately() throws Exception {
        for (Int1088 axis : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(1024)}) {
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            TestLevel level = (TestLevel) ((Unsafe) field.get(null)).allocateInstance(TestLevel.class);
            level.registries = RegistryAccess.builtinCopy().freeze();
            level.chunk = new LevelChunk(level, new ChunkPos(axis.shiftRight(4), axis.negate().shiftRight(4)));
            LevelChunkSection section = level.chunk.getSection(level.chunk.getSectionIndex(72));
            for (int x = 6; x <= 8; ++x)
                for (int y = 7; y <= 8; ++y)
                    for (int z = 6; z <= 8; ++z) section.setBlockState(x, y, z, Blocks.WATER.defaultBlockState());
            BlockPos center = level.chunk.getPos().getBlockAt(7, 72, 7);
            level.chunk.addPackedPostProcess(ProtoChunk.packOffsetCoordinates(center), level.chunk.getSectionIndex(72));
            level.chunk.postProcessGeneration();
            assertEquals(0, level.reads, "Enclosed source must stay entirely in local section storage");
            assertEquals(0, level.writes);
            assertTrue(level.chunk.getPostProcessing()[level.chunk.getSectionIndex(72)].isEmpty());

            section.setBlockState(7, 7, 7, Blocks.AIR.defaultBlockState());
            level.chunk.addPackedPostProcess(ProtoChunk.packOffsetCoordinates(center), level.chunk.getSectionIndex(72));
            level.chunk.postProcessGeneration();
            assertEquals(1, level.writes, "Exposed source must fall during finalization, not a later tick");
            assertEquals(center.below(), level.lastWrite);
            assertEquals(3, level.lastFlags);
            assertTrue(section.getBlockState(7, 7, 7).getFluidState().getValue(FlowingFluid.FALLING));
        }
    }

    private static final class TestLevel extends ServerLevel {
        RegistryAccess registries;
        LevelChunk chunk;
        int reads, writes, lastFlags;
        BlockPos lastWrite;

        private TestLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false);
        }

        @Override
        public RegistryAccess registryAccess() {
            return this.registries;
        }

        @Override
        public int getMinBuildHeight() {
            return 0;
        }

        @Override
        public int getHeight() {
            return 128;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            ++this.reads;
            return this.chunk.getBlockState(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return this.getBlockState(pos).getFluidState();
        }

        @Override
        public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursion) {
            ++this.writes;
            this.lastWrite = pos.immutable();
            this.lastFlags = flags;
            this.chunk.getSection(this.chunk.getSectionIndex(pos.getY())).setBlockState((int) pos.xLow() & 15, pos.getY() & 15, (int) pos.zLow() & 15, state);
            return true;
        }
    }
}
