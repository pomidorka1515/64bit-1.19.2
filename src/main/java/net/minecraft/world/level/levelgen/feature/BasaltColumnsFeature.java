package net.minecraft.world.level.levelgen.feature;

import com.google.common.collect.ImmutableList;
import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.ColumnFeatureConfiguration;

public class BasaltColumnsFeature extends Feature<ColumnFeatureConfiguration> {
    private static final ImmutableList<Block> CANNOT_PLACE_ON =
            ImmutableList.of(Blocks.LAVA, Blocks.BEDROCK, Blocks.MAGMA_BLOCK, Blocks.SOUL_SAND, Blocks.NETHER_BRICKS, Blocks.NETHER_BRICK_FENCE, Blocks.NETHER_BRICK_STAIRS, Blocks.NETHER_WART, Blocks.CHEST, Blocks.SPAWNER);
    private static final int CLUSTERED_REACH = 5;
    private static final int CLUSTERED_SIZE = 50;
    private static final int UNCLUSTERED_REACH = 8;
    private static final int UNCLUSTERED_SIZE = 15;

    public BasaltColumnsFeature(Codec<ColumnFeatureConfiguration> pCodec) {
        super(pCodec);
    }

    public boolean place(FeaturePlaceContext<ColumnFeatureConfiguration> pContext) {
        int i = pContext.chunkGenerator().getSeaLevel();
        BlockPos blockpos = pContext.origin();
        WorldGenLevel worldgenlevel = pContext.level();
        RandomSource randomsource = pContext.random();
        ColumnFeatureConfiguration columnfeatureconfiguration = pContext.config();
        BlockPos.MutableBlockPos cursor = blockpos.mutable();
        if (!canPlaceAt(worldgenlevel, i, cursor)) {
            return false;
        } else {
            int j = columnfeatureconfiguration.height().sample(randomsource);
            boolean flag = randomsource.nextFloat() < 0.9F;
            int k = Math.min(j, flag ? 5 : 8);
            int l = flag ? 50 : 15;
            boolean flag1 = false;

            for (BlockPos blockpos1 :
                    BlockPos.randomBetweenClosed(
                            randomsource,
                            l,
                            WorldBounds.subtractBlockOffset(blockpos.getX(), k),
                            blockpos.getY(),
                            WorldBounds.subtractBlockOffset(blockpos.getZ(), k),
                            WorldBounds.addBlockOffset(blockpos.getX(), k),
                            blockpos.getY(),
                            WorldBounds.addBlockOffset(blockpos.getZ(), k))) {
                int i1 = j - blockpos1.distManhattan(blockpos);
                if (i1 >= 0) {
                    flag1 |= this.placeColumn(worldgenlevel, i, blockpos1, i1, columnfeatureconfiguration.reach().sample(randomsource), cursor);
                }
            }

            return flag1;
        }
    }

    private boolean placeColumn(LevelAccessor pLevel, int pSeaLevel, BlockPos pPos, int pDistance, int pReach, BlockPos.MutableBlockPos cursor) {
        boolean flag = false;

        for (BlockPos blockpos :
                BlockPos.betweenClosed(
                        WorldBounds.subtractBlockOffset(pPos.getX(), pReach),
                        pPos.getY(),
                        WorldBounds.subtractBlockOffset(pPos.getZ(), pReach),
                        WorldBounds.addBlockOffset(pPos.getX(), pReach),
                        pPos.getY(),
                        WorldBounds.addBlockOffset(pPos.getZ(), pReach))) {
            int i = blockpos.distManhattan(pPos);
            cursor.set(blockpos);
            if (isAirOrLavaOcean(pLevel, pSeaLevel, blockpos) ? findSurface(pLevel, pSeaLevel, cursor, i) : findAir(pLevel, cursor, i)) {
                int j = pDistance - i / 2;

                for (; j >= 0; --j) {
                    if (isAirOrLavaOcean(pLevel, pSeaLevel, cursor)) {
                        this.setBlock(pLevel, cursor, Blocks.BASALT.defaultBlockState());
                        flag = true;
                    } else if (!pLevel.getBlockState(cursor).is(Blocks.BASALT)) {
                        break;
                    }
                    cursor.move(Direction.UP);
                }
            }
        }

        return flag;
    }

    private static boolean findSurface(LevelAccessor pLevel, int pSeaLevel, BlockPos.MutableBlockPos pPos, int pDistance) {
        while (pPos.getY() > pLevel.getMinBuildHeight() + 1 && pDistance > 0) {
            --pDistance;
            if (canPlaceAt(pLevel, pSeaLevel, pPos)) {
                return true;
            }

            pPos.move(Direction.DOWN);
        }

        return false;
    }

    private static boolean canPlaceAt(LevelAccessor pLevel, int pSeaLevel, BlockPos.MutableBlockPos pPos) {
        if (!isAirOrLavaOcean(pLevel, pSeaLevel, pPos)) {
            return false;
        } else {
            BlockState blockstate = pLevel.getBlockState(pPos.move(Direction.DOWN));
            pPos.move(Direction.UP);
            return !blockstate.isAir() && !CANNOT_PLACE_ON.contains(blockstate.getBlock());
        }
    }

    private static boolean findAir(LevelAccessor pLevel, BlockPos.MutableBlockPos pPos, int pDistance) {
        while (pPos.getY() < pLevel.getMaxBuildHeight() && pDistance > 0) {
            --pDistance;
            BlockState blockstate = pLevel.getBlockState(pPos);
            if (CANNOT_PLACE_ON.contains(blockstate.getBlock())) {
                return false;
            }

            if (blockstate.isAir()) {
                return true;
            }

            pPos.move(Direction.UP);
        }

        return false;
    }

    private static boolean isAirOrLavaOcean(LevelAccessor pLevel, int pSeaLevel, BlockPos pPos) {
        BlockState blockstate = pLevel.getBlockState(pPos);
        return blockstate.isAir() || blockstate.is(Blocks.LAVA) && pPos.getY() <= pSeaLevel;
    }
}
