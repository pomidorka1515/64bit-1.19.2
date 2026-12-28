package net.minecraft.util.profiling.jfr.stats;

import jdk.jfr.consumer.RecordedEvent;

import java.time.Duration;
import java.time.Instant;

public record TickTimeStat(Instant timestamp, Duration currentAverage) {
    public static TickTimeStat from(RecordedEvent pEvent) {
        return new TickTimeStat(pEvent.getStartTime(), pEvent.getDuration("averageTickDuration"));
    }
}
