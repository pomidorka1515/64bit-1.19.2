package net.minecraft.world.level.block;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.Test;

class BlockFaceBoundaryTest {
    @Test
    void mutableAndImmutableFacesOnlyTreatTheExactWorldLimitAsVoid() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var stone = Blocks.STONE.defaultBlockState();
        var level =
                new BlockGetter() {
                    public BlockEntity getBlockEntity(BlockPos pos) {
                        return null;
                    }

                    public BlockState getBlockState(BlockPos pos) {
                        return stone;
                    }

                    public FluidState getFluidState(BlockPos pos) {
                        return stone.getFluidState();
                    }

                    public int getHeight() {
                        return 384;
                    }

                    public int getMinBuildHeight() {
                        return -64;
                    }
                };
        List<Int1088> coordinates =
                new ArrayList<>(List.of(Int1088.ZERO, Int1088.MIN, Int1088.MAX, Int1088.MIN.add(Int1088.ONE), Int1088.MAX.subtract(Int1088.ONE), Int1088.of(-1, 7), Int1088.ONE.shiftLeftSaturated(1024)));
        for (int bit = 64; bit <= 1024; bit += 64) {
            Int1088 delta = Int1088.ONE.shiftLeftSaturated(bit);
            coordinates.add(Int1088.MIN.add(delta));
            coordinates.add(Int1088.MAX.subtract(delta));
        }
        for (Int1088 value : coordinates) {
            for (Direction face : Direction.values()) {
                for (BlockPos pos : new BlockPos[] {new BlockPos(value, 64, value), new BlockPos.MutableBlockPos().set(value, 64, value)}) {
                    boolean expected = (face == Direction.WEST || face == Direction.NORTH) && value.equals(Int1088.MIN) || (face == Direction.EAST || face == Direction.SOUTH) && value.equals(Int1088.MAX);
                    assertEquals(expected, Block.shouldRenderFace(stone, level, pos, face, pos));
                }
            }
        }
    }
}
