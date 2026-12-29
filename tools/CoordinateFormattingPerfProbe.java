package net.minecraft.core;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;

/** Decimal formatting allocation probe; no running client required. */
public final class CoordinateFormattingPerfProbe {
    private static volatile String sink;

    public static void main(String[] args) {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().getId();
        for (int bits : new int[] {32, 160, 512, 1024}) {
            Int1088 value = Int1088.ONE.shiftLeftSaturated(bits).add(Int1088.ONE).negate();
            for (int i = 0; i < 20_000; ++i) sink = value.toDecimalString();
            long bytes = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 20_000; ++i) sink = value.toDecimalString();
            bytes = bean.getThreadAllocatedBytes(thread) - bytes;
            System.out.printf("decimal-%d: %.1f B/op (%d output characters)%n", bits, bytes / 20_000.0, sink.length());
        }
    }
}
