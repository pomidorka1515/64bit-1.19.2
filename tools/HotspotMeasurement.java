package net.minecraft.client.renderer;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.function.LongSupplier;

/** Shared timing harness for both fork-specific and external-tree workloads. */
public class HotspotMeasurement {
    public static final int OPERATIONS = 100000;
    private static volatile long sink;
    private static final ThreadMXBean BEAN = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    public static long measure(String label, LongSupplier operation) {
        return measure(label, OPERATIONS, operation);
    }

    public static long measure(String label, int operations, LongSupplier operation) {
        int warmup = Integer.getInteger("hotspot.warmup", 10);
        int samples = Integer.getInteger("hotspot.samples", 7);
        if (operations < 1 || warmup < 1 || samples < 1)
            throw new IllegalArgumentException("Counts must be positive");
        boolean allocation = BEAN.isThreadAllocatedMemorySupported();
        boolean cpuTime = BEAN.isCurrentThreadCpuTimeSupported();
        if (allocation && !BEAN.isThreadAllocatedMemoryEnabled())
            BEAN.setThreadAllocatedMemoryEnabled(true);
        if (cpuTime && !BEAN.isThreadCpuTimeEnabled())
            BEAN.setThreadCpuTimeEnabled(true);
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
            if (sink != expected)
                throw new AssertionError(label + ": unstable checksum");
        }
        Arrays.sort(wall);
        Arrays.sort(cpu);
        Arrays.sort(bytes);
        System.out.printf(
                "%s: median %.2f ns/op, %.2f cpu-ns/op, %.2f B/op; checksum=%d%n",
                label, wall[samples / 2] / (double) operations, cpuTime ? cpu[samples / 2] / (double) operations : Double.NaN, allocation ? bytes[samples / 2] / (double) operations : Double.NaN, sink);
        return sink;
    }
}
