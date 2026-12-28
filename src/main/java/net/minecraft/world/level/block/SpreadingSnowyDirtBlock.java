package net.minecraft.world.level.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LayerLightEngine;

public abstract class SpreadingSnowyDirtBlock extends SnowyDirtBlock {
    protected SpreadingSnowyDirtBlock(BlockBehaviour.Properties pProperties) {
        super(pProperties);
    }

    private static boolean canBeGrass(BlockState pState, LevelReader pLevelReader, BlockPos pPos) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return canBeGrass(pState, pLevelReader, pPos, scratch.pos().setWithOffset(pPos, Direction.UP));
        }
    }

    private static boolean canBeGrass(BlockState pState, LevelReader pLevelReader, BlockPos pPos, BlockPos blockpos) {
        BlockState blockstate = pLevelReader.getBlockState(blockpos);
        if (blockstate.is(Blocks.SNOW) && blockstate.getValue(SnowLayerBlock.LAYERS) == 1) {
            return true;
        } else if (blockstate.getFluidState().getAmount() == 8) {
            return false;
        } else {
            int i = LayerLightEngine.getLightBlockInto(pLevelReader, pState, pPos, blockstate, blockpos, Direction.UP, blockstate.getLightBlock(pLevelReader, blockpos));
            return i < pLevelReader.getMaxLightLevel();
        }
    }

    private static boolean canPropagate(BlockState pState, LevelReader pLevel, BlockPos pPos) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos blockpos = scratch.pos().setWithOffset(pPos, Direction.UP);
            return canBeGrass(pState, pLevel, pPos, blockpos) && !pLevel.getFluidState(blockpos).is(FluidTags.WATER);
        }
    }

    public void randomTick(BlockState pState, ServerLevel pLevel, BlockPos pPos, RandomSource pRandom) {
        try (BlockPosScratch target = BlockPosScratch.acquire(); BlockPosScratch above = BlockPosScratch.acquire()) {
            this.randomTick(pState, pLevel, pPos, pRandom, target.pos(), above.pos());
        }
    }

    private void randomTick(BlockState pState, ServerLevel pLevel, BlockPos pPos, RandomSource pRandom, BlockPos.MutableBlockPos target, BlockPos.MutableBlockPos above) {
        if (!canBeGrass(pState, pLevel, pPos)) {
            pLevel.setBlockAndUpdate(pPos, Blocks.DIRT.defaultBlockState());
        } else {
            if (pLevel.getMaxLocalRawBrightness(above.setWithOffset(pPos, Direction.UP)) >= 9) {
                BlockState blockstate = this.defaultBlockState();

                for (int i = 0; i < 4; ++i) {
                    BlockPos blockpos = target.setWithOffset(pPos, pRandom.nextInt(3) - 1, pRandom.nextInt(5) - 3, pRandom.nextInt(3) - 1);
                    if (pLevel.getBlockState(blockpos).is(Blocks.DIRT) && canPropagate(blockstate, pLevel, blockpos)) {
                        pLevel.setBlockAndUpdate(blockpos, blockstate.setValue(SNOWY, Boolean.valueOf(pLevel.getBlockState(above.setWithOffset(blockpos, Direction.UP)).is(Blocks.SNOW))));
                    }
                }
            }
        }
    }
}
