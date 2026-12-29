package net.minecraft.core;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.SectorVec3;

public interface BlockSource extends Position {
    @Override
    default SectorVec3 exactPosition() {
        BlockPos pos = this.getPos();
        return SectorVec3.fromBlockAndFraction(pos.getX(), 0.5D, this.y(), pos.getZ(), 0.5D);
    }

    double y();

    BlockPos getPos();

    BlockState getBlockState();

    <T extends BlockEntity> T getEntity();

    ServerLevel getLevel();
}
