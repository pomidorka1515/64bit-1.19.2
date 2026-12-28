package net.minecraft.world.level.levelgen.feature;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.SpringConfiguration;

public class SpringFeature extends Feature<SpringConfiguration> {
    public SpringFeature(Codec<SpringConfiguration> p_66914_) {
        super(p_66914_);
    }

    public boolean place(FeaturePlaceContext<SpringConfiguration> p_160404_) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return this.place(p_160404_, scratch.pos());
        }
    }

    private boolean place(FeaturePlaceContext<SpringConfiguration> p_160404_, BlockPos.MutableBlockPos cursor) {
        SpringConfiguration springconfiguration = p_160404_.config();
        WorldGenLevel worldgenlevel = p_160404_.level();
        BlockPos blockpos = p_160404_.origin();
        if (!worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.UP)).is(springconfiguration.validBlocks)) {
            return false;
        } else if (springconfiguration.requiresBlockBelow && !worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.DOWN)).is(springconfiguration.validBlocks)) {
            return false;
        } else {
            BlockState blockstate = worldgenlevel.getBlockState(blockpos);
            if (!blockstate.isAir() && !blockstate.is(springconfiguration.validBlocks)) {
                return false;
            } else {
                int i = 0;
                int j = 0;
                if (worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.WEST)).is(springconfiguration.validBlocks)) {
                    ++j;
                }

                if (worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.EAST)).is(springconfiguration.validBlocks)) {
                    ++j;
                }

                if (worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.NORTH)).is(springconfiguration.validBlocks)) {
                    ++j;
                }

                if (worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.SOUTH)).is(springconfiguration.validBlocks)) {
                    ++j;
                }

                if (worldgenlevel.getBlockState(cursor.setWithOffset(blockpos, Direction.DOWN)).is(springconfiguration.validBlocks)) {
                    ++j;
                }

                int k = 0;
                if (worldgenlevel.isEmptyBlock(cursor.setWithOffset(blockpos, Direction.WEST))) {
                    ++k;
                }

                if (worldgenlevel.isEmptyBlock(cursor.setWithOffset(blockpos, Direction.EAST))) {
                    ++k;
                }

                if (worldgenlevel.isEmptyBlock(cursor.setWithOffset(blockpos, Direction.NORTH))) {
                    ++k;
                }

                if (worldgenlevel.isEmptyBlock(cursor.setWithOffset(blockpos, Direction.SOUTH))) {
                    ++k;
                }

                if (worldgenlevel.isEmptyBlock(cursor.setWithOffset(blockpos, Direction.DOWN))) {
                    ++k;
                }

                if (j == springconfiguration.rockCount && k == springconfiguration.holeCount) {
                    worldgenlevel.setBlock(blockpos, springconfiguration.state.createLegacyBlock(), 2);
                    worldgenlevel.scheduleTick(blockpos, springconfiguration.state.getType(), 0);
                    ++i;
                }

                return i > 0;
            }
        }
    }
}
