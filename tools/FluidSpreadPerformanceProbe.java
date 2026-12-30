package net.minecraft.world.level.material;

import java.lang.reflect.Proxy;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;

/** Water's actual side-spread search on a flat ledge, with an optional nearby drop. */
public final class FluidSpreadPerformanceProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        for (int bits : new int[] {0, 160, 1024}) {
            Int1088 x = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            BlockPos center = new BlockPos(x, 64, x.negate());
            for (int drop : new int[] {0, 1, 4}) {
                BlockPos hole = center.east(drop).below();
                LevelReader reader = (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class}, (proxy, method, arguments) -> {
                    BlockPos pos = (BlockPos) arguments[0];
                    var state = (pos.getY() < 64 && (drop == 0 || !pos.equals(hole)) ? Blocks.STONE : pos.equals(center) ? Blocks.WATER : Blocks.AIR).defaultBlockState();
                    return switch (method.getName()) {
                        case "getBlockState" -> state;
                        case "getFluidState" -> state.getFluidState();
                        default -> throw new AssertionError(method.getName());
                    };
                });
                HotspotMeasurement.measure("water spread bits=" + bits + " drop=" + drop, 1000, () -> {
                    long checksum = 0;
                    for (int trial = 0; trial < 1000; ++trial) {
                        var spread = water.getSpread(reader, center, Blocks.WATER.defaultBlockState());
                        for (var entry : spread.entrySet()) checksum = checksum * 31 + entry.getKey().ordinal() * 8 + entry.getValue().getAmount();
                    }
                    return checksum;
                });
            }
        }
    }
}
