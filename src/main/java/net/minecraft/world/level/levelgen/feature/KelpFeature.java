package net.minecraft.world.level.levelgen.feature;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public class KelpFeature extends Feature<NoneFeatureConfiguration> {
    public KelpFeature(Codec<NoneFeatureConfiguration> p_66219_) {
        super(p_66219_);
    }

    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> p_159956_) {
        try (BlockPosScratch stem = BlockPosScratch.acquire(); BlockPosScratch neighbor = BlockPosScratch.acquire()) {
            return this.place(p_159956_, stem.pos(), neighbor.pos());
        }
    }

    private boolean place(FeaturePlaceContext<NoneFeatureConfiguration> p_159956_, BlockPos.MutableBlockPos blockpos1, BlockPos.MutableBlockPos neighbor) {
        int i = 0;
        WorldGenLevel worldgenlevel = p_159956_.level();
        BlockPos blockpos = p_159956_.origin();
        RandomSource randomsource = p_159956_.random();
        int j = worldgenlevel.getHeight(Heightmap.Types.OCEAN_FLOOR, blockpos.getX(), blockpos.getZ());
        blockpos1.set(blockpos).setY(j);
        if (worldgenlevel.getBlockState(blockpos1).is(Blocks.WATER)) {
            BlockState blockstate = Blocks.KELP.defaultBlockState();
            BlockState blockstate1 = Blocks.KELP_PLANT.defaultBlockState();
            int k = 1 + randomsource.nextInt(10);

            for (int l = 0; l <= k; ++l) {
                if (worldgenlevel.getBlockState(blockpos1).is(Blocks.WATER) && worldgenlevel.getBlockState(neighbor.setWithOffset(blockpos1, Direction.UP)).is(Blocks.WATER) && blockstate1.canSurvive(worldgenlevel, blockpos1)) {
                    if (l == k) {
                        worldgenlevel.setBlock(blockpos1.immutable(), blockstate.setValue(KelpBlock.AGE, Integer.valueOf(randomsource.nextInt(4) + 20)), 2);
                        ++i;
                    } else {
                        worldgenlevel.setBlock(blockpos1.immutable(), blockstate1, 2);
                    }
                } else if (l > 0) {
                    blockpos1.move(Direction.DOWN);
                    if (blockstate.canSurvive(worldgenlevel, blockpos1) && !worldgenlevel.getBlockState(neighbor.setWithOffset(blockpos1, Direction.DOWN)).is(Blocks.KELP)) {
                        worldgenlevel.setBlock(blockpos1.immutable(), blockstate.setValue(KelpBlock.AGE, Integer.valueOf(randomsource.nextInt(4) + 20)), 2);
                        ++i;
                    }
                    break;
                }

                blockpos1.move(Direction.UP);
            }
        }

        return i > 0;
    }
}
