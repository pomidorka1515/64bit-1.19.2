package net.minecraft.world.level.levelgen.placement;

import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;

abstract class SinglePlacement extends PlacementModifier {
    @Nullable abstract BlockPos position(PlacementContext context, RandomSource random, BlockPos pos);

    @Override
    public final Stream<BlockPos> getPositions(PlacementContext context, RandomSource random, BlockPos pos) {
        return Stream.ofNullable(position(context, random, pos));
    }
}
