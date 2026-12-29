package net.minecraft.client.renderer;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Cached state predicates used by meshing, lighting and collision. */
public final class BlockStateHotspotProbe {
    private static final int COUNT = HotspotMeasurement.OPERATIONS;

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // The game builds these after loading tags; bootstrap alone does not.
        Blocks.rebuildCache();
        BlockState[] palette = {
                Blocks.AIR.defaultBlockState(),
                Blocks.STONE.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                Blocks.OAK_SLAB.defaultBlockState(),
                Blocks.GLASS.defaultBlockState(),
                Blocks.OAK_LEAVES.defaultBlockState(),
                Blocks.TORCH.defaultBlockState(),
                Blocks.OAK_STAIRS.defaultBlockState()};
        Direction[] directions = Direction.values();
        for (boolean mixed : new boolean[] {false, true}) {
            HotspotMeasurement.measure(
                    "state render+light predicates mixed=" + mixed,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < COUNT; ++i) {
                            BlockState state = palette[mixed ? ((i * 73) & 7) : 1];
                            sum += state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                            sum += state.getLightEmission();
                            if (state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                                sum += 32;
                            if (state.canOcclude())
                                sum += 64;
                        }
                        return sum;
                    });
            HotspotMeasurement.measure(
                    "state collision+support predicates mixed=" + mixed,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < COUNT; ++i) {
                            BlockState state = palette[mixed ? ((i * 73) & 7) : 1];
                            if (state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                                ++sum;
                            if (state.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, directions[i % 6]))
                                sum += 2;
                        }
                        return sum;
                    });
        }
    }
}
