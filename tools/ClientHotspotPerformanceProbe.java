package net.minecraft.client.renderer;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.function.LongSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;

/** Headless, non-gating microbenchmarks; not an FPS or chunk-throughput test. */
public final class ClientHotspotPerformanceProbe {
    public static final int OPERATIONS = 100000;
    private static volatile long sink;
    private static final com.sun.management.ThreadMXBean BEAN =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    public static void main(String[] args) {
        for (int bits : new int[] {0, 160, 1024}) {
            for (int sign : new int[] {-1, 1}) {
                Int1088 first = bits == 0 ? Int1088.fromLong(-16)
                        : Int1088.ONE.shiftLeftSaturated(bits).multiplySaturated(sign);
                ViewArea.AxisIndex axis = new ViewArea.AxisIndex(first, 33);
                BlockPos[] positions = new BlockPos[1024];
                for (int i = 0; i < positions.length; ++i) {
                    Int1088 block = axis.blocks[i % 33].addSaturated(i & 15);
                    positions[i] = new BlockPos(block, 64, block);
                }
                String label = "render-index bits=" + bits + " sign=" + sign;
                long old = measure(label + " remainder", () -> lookup(positions, axis, false));
                long next = measure(label + " window", () -> lookup(positions, axis, true));
                if (old != next) throw new AssertionError("Index checksum mismatch");
            }
        }
    }

    private static long lookup(BlockPos[] positions, ViewArea.AxisIndex axis, boolean optimized) {
        long checksum = 0;
        for (int i = 0; i < OPERATIONS; ++i) {
            BlockPos pos = positions[i & 1023];
            checksum += optimized ? axis.slot(axis.blockOffset(pos, true))
                    : ViewArea.floorMod(pos.getX().shiftRight(4), 33);
        }
        return checksum;
    }

    public static long measure(String label, LongSupplier operation) {
        return measure(label, OPERATIONS, operation);
    }

    public static long measure(String label, int operations, LongSupplier operation) {
        int warmup = Integer.getInteger("hotspot.warmup", 10);
        int samples = Integer.getInteger("hotspot.samples", 7);
        if (operations < 1 || warmup < 1 || samples < 1) throw new IllegalArgumentException("Counts must be positive");
        boolean allocation = BEAN.isThreadAllocatedMemorySupported();
        boolean cpuTime = BEAN.isCurrentThreadCpuTimeSupported();
        if (allocation && !BEAN.isThreadAllocatedMemoryEnabled()) BEAN.setThreadAllocatedMemoryEnabled(true);
        if (cpuTime && !BEAN.isThreadCpuTimeEnabled()) BEAN.setThreadCpuTimeEnabled(true);
        for (int i = 0; i < warmup; ++i) sink = operation.getAsLong();
        long thread = Thread.currentThread().getId();
        long[] wall = new long[samples], cpu = new long[samples], bytes = new long[samples];
        long expected = sink;
        for (int i = 0; i < wall.length; ++i) {
            long allocated = allocation ? BEAN.getThreadAllocatedBytes(thread) : 0;
            long startCpu = cpuTime ? BEAN.getCurrentThreadCpuTime() : 0;
            long start = System.nanoTime();
            sink = operation.getAsLong();
            wall[i] = System.nanoTime() - start;
            cpu[i] = cpuTime ? BEAN.getCurrentThreadCpuTime() - startCpu : 0;
            bytes[i] = allocation ? BEAN.getThreadAllocatedBytes(thread) - allocated : 0;
            if (sink != expected) throw new AssertionError(label + ": unstable checksum");
        }
        Arrays.sort(wall);
        Arrays.sort(cpu);
        Arrays.sort(bytes);
        System.out.printf("%s: median %.2f ns/op, %.2f cpu-ns/op, %.2f B/op; checksum=%d%n",
                label, wall[samples / 2] / (double) operations,
                cpuTime ? cpu[samples / 2] / (double) operations : Double.NaN,
                allocation ? bytes[samples / 2] / (double) operations : Double.NaN, sink);
        return sink;
    }
}
