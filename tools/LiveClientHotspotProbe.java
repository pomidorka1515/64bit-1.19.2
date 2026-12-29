package net.minecraft.client.renderer;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Isolated live-profile targets; not an FPS benchmark. */
public final class LiveClientHotspotProbe {
    private static volatile long sink;
    private static final ThreadMXBean BEAN = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final int OPS = 100_000;

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BEAN.setThreadAllocatedMemoryEnabled(true);
        for (int bits : new int[] {32, 160, 1024}) {
            Int1088[] inputs = new Int1088[256];
            for (int i = 0; i < inputs.length; ++i) {
                Int1088 n = Int1088.ONE.shiftLeftSaturated(bits).add(Int1088.fromLong(i * 8191L + 1));
                inputs[i] = (i & 1) == 0 ? n : n.negate();
            }
            measure(
                    "rounded-" + bits,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPS; ++i) sum += Double.doubleToRawLongBits(inputs[i & 255].toDoubleRounded());
                        sink = sum;
                    });
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockGetter level =
                    new BlockGetter() {
                        public BlockEntity getBlockEntity(BlockPos p) {
                            return null;
                        }

                        public BlockState getBlockState(BlockPos p) {
                            return Blocks.STONE.defaultBlockState();
                        }

                        public FluidState getFluidState(BlockPos p) {
                            return getBlockState(p).getFluidState();
                        }

                        public int getHeight() {
                            return 384;
                        }

                        public int getMinBuildHeight() {
                            return -64;
                        }
                    };
            measure(
                    "face-boundary-" + bits,
                    () -> {
                        long sum = 0;
                        for (int i = 0; i < OPS; ++i) {
                            pos.set(inputs[i & 255], 64, inputs[(i + 1) & 255]);
                            if (Block.shouldRenderFace(Blocks.STONE.defaultBlockState(), level, pos, Direction.WEST, pos))
                                ++sum;
                        }
                        sink = sum;
                    });
        }
    }

    private static void measure(String label, Runnable operation) {
        for (int i = 0; i < 15; ++i) operation.run();
        long[] cpu = new long[9], bytes = new long[9];
        long id = Thread.currentThread().getId();
        for (int i = 0; i < cpu.length; ++i) {
            long b = BEAN.getThreadAllocatedBytes(id), t = BEAN.getCurrentThreadCpuTime();
            operation.run();
            cpu[i] = BEAN.getCurrentThreadCpuTime() - t;
            bytes[i] = BEAN.getThreadAllocatedBytes(id) - b;
        }
        Arrays.sort(cpu);
        Arrays.sort(bytes);
        System.out.printf("%s %.2f CPU ns/op %.2f B/op checksum=%d%n", label, cpu[4] / (double) OPS, bytes[4] / (double) OPS, sink);
    }
}
