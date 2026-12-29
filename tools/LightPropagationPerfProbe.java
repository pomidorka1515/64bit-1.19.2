package net.minecraft.world.level.lighting;

import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.material.FluidState;

/** Actual skylight propagation, not map/coordinate microbenchmarks. No saves are opened.
 * One measured operation includes fresh engine setup, propagation, and light-value verification.
 */
public final class LightPropagationPerfProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (boolean porous : new boolean[] {false, true}) {
            measure(porous);
        }
    }

    private static void measure(boolean porous) {
        BlockGetter terrain = new BlockGetter() {
            public BlockEntity getBlockEntity(BlockPos pos) {
                return null;
            }
            public BlockState getBlockState(BlockPos pos) {
                // Reproducible porous terrain: exercises blocked edges as well as
                // the open-air propagation used by the original light probes.
                long hash = RandomSupport.mixStafford13(pos.xLow() * 31 + pos.zLow() * 8191 + pos.getY() * 131071L);
                return (porous && pos.getY() < 12 && (hash & 3) == 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            }
            public FluidState getFluidState(BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }
            public int getMinBuildHeight() {
                return -64;
            }
            public int getHeight() {
                return 384;
            }
        };
        LightChunkGetter source = new LightChunkGetter() {
            public BlockGetter getChunkForLighting(Int1088 x, Int1088 z) {
                return terrain;
            }
            public BlockGetter getLevel() {
                return terrain;
            }
        };
        for (int bits : new int[] {0, 160, 1024}) {
            Int1088 origin = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
            HotspotMeasurement.measure("skylight propagation porous=" + porous + " bits=" + bits, 1, () -> {
                SkyLightEngine engine = new SkyLightEngine(source);
                SectionPos section = SectionPos.of(origin.shiftRight(4), 0, Int1088.ZERO);
                engine.storage.setLevel(section, 0);
                engine.enableLightSources(section.chunk(), true);
                while (engine.hasLightWork()) engine.runUpdates(Integer.MAX_VALUE, true, true);
                long checksum = 0;
                for (int y = -16; y < 32; ++y)
                    for (int x = 0; x < 16; ++x)
                        for (int z = 0; z < 16; ++z)
                            checksum = checksum * 31 + engine.getLightValue(new BlockPos(origin.addSaturated(x), y, Int1088.fromLong(z)));
                return checksum;
            });
        }
    }
}
